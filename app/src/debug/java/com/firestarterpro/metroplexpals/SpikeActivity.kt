package com.firestarterpro.metroplexpals

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/**
 * THROWAWAY. Measures how fast the watch and phone can talk. Never touches the pal or its save.
 *
 * Plain start: the crown moves the phone's dot, and a tap on the phone buzzes here.
 * Tap the watch: 500 messages at 10 a second, then at 20 (about 2 minutes).
 * Hold the watch: 7.5 minutes of play without the link, then 7.5 with it.
 * Speed run:   --es run test --ei hz 10 --ei count 500 --es tag bt
 * Battery run: --es run play --ei secs 900 --ez link true --es tag link
 */
class SpikeActivity : Activity(), MessageClient.OnMessageReceivedListener, SensorEventListener {
    private val main = Handler(Looper.getMainLooper())
    private val messages by lazy { Wearable.getMessageClient(this) }
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val battery by lazy { getSystemService(BatteryManager::class.java) }
    private lateinit var face: View
    private var phone: Node? = null
    private var crown = 0f
    private var tilt = 0f
    private var crownSentAt = 0L
    private var crownQueued = false
    private var status = "Looking for the phone"
    private var buzzes = 0
    private var turns = 0
    private var front = false

    private inner class Run(val tag: String, val hz: Int, val count: Int, val play: Boolean, val link: Boolean, val then: (() -> Unit)?) {
        val id = (System.currentTimeMillis() and 0x7fffffff).toInt()
        val sent = LongArray(count); val rtt = LongArray(count) { -1 }; val bt = ByteArray(count)
        var next = 0; var back = 0; var twice = 0; var late = 0; var top = -1; var failed = 0; var paused = 0
        val t0Up = SystemClock.uptimeMillis() + 500; val notes = ArrayList<String>(); val power = ArrayList<String>()
        var startNs = 0L; var endNs = 0L; var buzzAt = 0L; val buzz0 = buzzes; val turn0 = turns
    }
    private var run: Run? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 0.5f } // The same for every battery run.
        face = Face(this).apply { isFocusableInTouchMode = true; setOnClickListener { if (run == null) find { speed() } }; setOnLongClickListener { if (run == null && !draining) { draining = true; find { drain() } }; true } }
        setContentView(face); face.requestFocus()
        messages.addListener(this)
        if (b == null) find { accept(intent) } else find { } // Brought back by the system: do not repeat an old run.
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); find { accept(i) } }
    override fun onResume() { super.onResume(); front = true; sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    override fun onPause() { super.onPause(); front = false; sensors.unregisterListener(this); run?.let { it.paused++; it.notes += "left the screen at ${it.next}"; if (it.play && it.endNs == 0L) wrap(it) } }
    override fun onDestroy() { super.onDestroy(); messages.removeListener(this); main.removeCallbacksAndMessages(null) }

    private fun accept(i: Intent) {
        val tag = i.getStringExtra("tag") ?: "run"
        when (i.getStringExtra("run")) {
            "test" -> begin(Run(tag, i.getIntExtra("hz", 10), i.getIntExtra("count", 500), false, true, null))
            "play" -> { val s = i.getIntExtra("secs", 900); begin(Run(tag, 20, s * 20, true, i.getBooleanExtra("link", true), null)) }
        }
        i.removeExtra("run")
    }
    private fun way() = if (phone?.isNearby == true) "bluetooth" else "network"
    private fun speed() = begin(Run(way(), 10, 500, false, true) { begin(Run(way(), 20, 500, false, true, null)) })
    private var answered = false
    private var draining = false
    /** Waits until this screen is showing and, for the link, until the phone app answers. */
    private fun ready(link: Boolean, asked: Int = 0, then: () -> Unit) {
        if (front && (!link || answered)) { answered = false; then(); return }
        status = if (!front) "Open this screen" else "Open Pals Spike on the phone to start the second half"; face.invalidate()
        if (link) phone?.let { messages.sendMessage(it.id, Wire.PING, Wire.ping(Wire.Ping(READY, 0, 0, crown, tilt, false))) }
        if (asked % 10 == 0) { if (asked > 0) vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 120, 120, 120, 120, 120), -1)); find { } }
        main.postDelayed({ ready(link, asked + 1, then) }, 1000)
    }
    /** Without the link first, then with it. The first link block, on its own earlier, balances the order. */
    private fun drain() {
        val plan = ArrayDeque(listOf(false, true))
        fun next() { val on = plan.removeFirstOrNull() ?: run { draining = false; return }; ready(on) { begin(Run(if (on) "battery-link" else "battery-alone", 20, 9_000, true, on) { next() }) } }
        next()
    }

    private fun find(then: () -> Unit) {
        Wearable.getCapabilityClient(this).getCapability(Wire.PHONE, CapabilityClient.FILTER_REACHABLE).addOnCompleteListener { t ->
            val nodes = if (t.isSuccessful) t.result.nodes else emptySet()
            phone = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
            status = phone?.let { if (it.isNearby) "Phone nearby" else "Phone through the network" } ?: "No phone: ${t.exception?.message ?: "open Pals Spike on it"}"
            Log.i(TAG, "find: $status, ${nodes.size} node(s)"); face.invalidate(); then()
        }
    }

    // ---- runs
    private fun begin(r: Run) {
        if (run != null) { Log.w(TAG, "busy, ignored ${r.tag}"); return }
        if (r.link && phone == null) { Log.w(TAG, "REFUSED ${r.tag}: no phone"); return }
        run = r; if (!front) { r.paused++; r.notes += "started off the screen" }; note(r, "start"); r.startNs = SystemClock.elapsedRealtimeNanos(); Log.i(TAG, "BEGIN ${r.tag} hz=${r.hz} count=${r.count} play=${r.play} link=${r.link}")
        if (r.play) sample(r)
        main.postAtTime({ step(r) }, r.t0Up)
    }
    private fun note(r: Run, at: String) { r.notes += "$at: nearby=${phone?.isNearby} ${power()}" }

    private fun step(r: Run) {
        if (r.endNs != 0L) return
        if (r.play && r.link && r.back == 0 && r.next == 10 * r.hz) { Log.w(TAG, "ABORT ${r.tag}: no reply in 10 s"); run = null; draining = false; status = "No replies: open Pals Spike on the phone, then hold again"; face.invalidate(); return }
        val n = r.next++
        if (r.play) face.invalidate() // The only thing that draws in a battery run, so both kinds draw the same amount.
        if (r.link) {
            r.sent[n] = SystemClock.elapsedRealtimeNanos()
            val body = Wire.ping(Wire.Ping(r.id, n, r.sent[n], crown, tilt, r.play))
            val node = phone
            if (node == null) r.failed++ else messages.sendMessage(node.id, Wire.PING, body).addOnFailureListener { r.failed++ }
        } else if (SystemClock.uptimeMillis() - r.buzzAt >= Wire.BUZZ_EVERY_MS) { r.buzzAt = SystemClock.uptimeMillis(); buzz() } // The no-link battery run buzzes just as often.
        if (r.endNs == 0L && r.next < r.count) main.postAtTime({ step(r) }, r.t0Up + r.next * 1000L / r.hz)
        else wrap(r)
    }
    /** Stop sending, then allow ten seconds for the last replies. */
    private fun wrap(r: Run) { if (r.endNs == 0L) { r.endNs = SystemClock.elapsedRealtimeNanos(); main.postDelayed({ find { finish(r) } }, 10_000) } }
    private fun sample(r: Run) {
        if (run !== r || r.endNs != 0L) return
        r.power += "${(SystemClock.elapsedRealtimeNanos() - r.startNs) / 1_000_000_000},${power()}"
        main.postDelayed({ sample(r) }, 5_000)
    }
    private fun power(): String {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return "uAh=${battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)} uA=${battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)} pct=${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} plugged=${i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)} tempC10=${i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)}"
    }
    private fun finish(r: Run) {
        note(r, "end"); val got = r.rtt.filter { it >= 0 }.sorted(); fun ms(q: Double) = got.getOrNull(((r.next - 1) * q).toInt())?.let { it / 1e6 } ?: -1.0 // -1: that share was lost
        val secs = (r.endNs - r.startNs - 500_000_000) / 1e9
        val line = if (r.link) "%s %d/s: median %.0f ms, slowest 5%% from %.0f ms, worst %.0f ms, lost %d of %d, failed %d, twice %d, out of order %d, buzzes %d, crown %d, paused %d, real rate %.1f/s".format(r.tag, r.hz, ms(.5), ms(.95), (got.lastOrNull() ?: -1_000_000L) / 1e6, r.next - got.size, r.next, r.failed, r.twice, r.late, buzzes - r.buzz0, turns - r.turn0, r.paused, (r.next - 1) / secs) else "${r.tag}: no link, buzzes ${buzzes - r.buzz0}, paused ${r.paused}"
        val out = File(getExternalFilesDir(null), "spike").apply { mkdirs() }
        File(out, "${r.tag}-${r.hz}hz-${System.currentTimeMillis() / 1000}.csv").printWriter().use { w ->
            w.println("# $line"); r.notes.forEach { w.println("# $it") }; r.power.forEach { w.println("# power,$it") }
            if (r.link) { w.println("seq,sent_us,rtt_us,phone_bluetooth"); for (n in 0 until r.next) w.println("$n,${(r.sent[n] - r.startNs) / 1000},${if (r.rtt[n] < 0) -1 else r.rtt[n] / 1000},${r.bt[n]}") }
        }
        status = line; Log.i(TAG, "DONE $line"); run = null; face.invalidate(); r.then?.let { main.postDelayed(it, 2000) }
    }

    // ---- the link
    override fun onMessageReceived(e: MessageEvent) {
        val now = SystemClock.elapsedRealtimeNanos()
        when (e.path) {
            Wire.PONG -> { val p = Wire.ping(e.data); if (p.run == READY) { answered = true; return }; val r = run ?: return; if (p.run != r.id || now - p.sentNs > 10_000_000_000L) return // Over ten seconds is lost, the same for every message.
                if (r.rtt[p.seq] >= 0) { r.twice++; return }
                r.rtt[p.seq] = now - p.sentNs; r.bt[p.seq] = e.data[Wire.BT]; r.back++; if (p.seq < r.top) r.late++ else r.top = p.seq }
            Wire.LEFT -> run?.let { it.paused++; it.notes += "phone app left the screen at ${it.next}" }
            Wire.TAP -> { buzz(); phone?.let { messages.sendMessage(it.id, Wire.FELT, e.data) } }
        }
        if (run?.play != true) face.invalidate()
    }
    private fun buzz() { buzzes++; vibrator.vibrate(VibrationEffect.createOneShot(40, 180)) }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(e)
        crown -= e.getAxisValue(MotionEvent.AXIS_SCROLL); turns++; if (run?.play != true) face.invalidate()
        if (run == null && !crownQueued) { crownQueued = true; main.postAtTime({ crownQueued = false; crownSentAt = SystemClock.uptimeMillis(); phone?.let { messages.sendMessage(it.id, Wire.CROWN, Wire.crown(crown)) } }, crownSentAt + 50) } // At most 20 a second, always ending on the latest.
        return true
    }
    override fun onSensorChanged(e: SensorEvent) { tilt = e.values[0] }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    /** Draws all the time during a battery run, as a game would. */
    private inner class Face(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        override fun onDraw(g: Canvas) {
            val w = width / 2f; val a = crown * 0.35f + if (run?.play == true) SystemClock.uptimeMillis() / 700f else 0f
            p.color = Color.rgb(50, 60, 80); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; g.drawCircle(w, w, w * .84f, p); p.style = Paint.Style.FILL
            p.color = Color.rgb(255, 190, 70); g.drawCircle(w + cos(a) * w * .84f, w + sin(a) * w * .84f, w * .09f, p)
            p.color = Color.WHITE; p.textSize = w * .115f
            val text = run?.let { "${it.tag}\n${it.hz} a second\n${it.next} of ${it.count}\n${it.back} back" } ?: status
            val words = text.split("\n").flatMap { l -> l.split(" ").fold(mutableListOf("")) { out, s -> if ((out.last() + " " + s).length > 24) out.add(s) else out[out.size - 1] = (out.last() + " " + s).trim(); out } }
            words.forEachIndexed { i, s -> g.drawText(s, w, w + (i - (words.size - 1) / 2f) * w * .145f, p) }
        }
    }
    private companion object { const val TAG = "PalsSpike"; const val READY = -1 }
}
