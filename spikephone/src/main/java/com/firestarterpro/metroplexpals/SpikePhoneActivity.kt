package com.firestarterpro.metroplexpals

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable

/** THROWAWAY. Shows the crown as a dot, sends every ping straight back, and buzzes the watch when tapped. */
class SpikePhoneActivity : Activity(), MessageClient.OnMessageReceivedListener {
    private val messages by lazy { Wearable.getMessageClient(this) }
    private lateinit var stage: View
    private var watch: String? = null
    private var link = "Looking for the watch"
    private var crown = 0f
    private var tilt = 0f
    private var pings = 0
    private var buzzAt = 0L
    private val taps = ArrayList<Double>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stage = Stage(this); setContentView(stage)
    }
    override fun onStart() { super.onStart(); messages.addListener(this); find() }
    override fun onStop() { super.onStop(); watch?.let { messages.sendMessage(it, Wire.LEFT, ByteArray(0)) }; messages.removeListener(this); Log.i(TAG, "phone app left the screen") }

    private fun find() {
        Wearable.getCapabilityClient(this).getCapability(Wire.WATCH, CapabilityClient.FILTER_REACHABLE).addOnCompleteListener { t ->
            val n = if (t.isSuccessful) t.result.nodes.let { all -> all.firstOrNull { it.isNearby } ?: all.firstOrNull() } else null
            watch = n?.id; link = n?.let { if (it.isNearby) "Watch nearby" else "Watch through the network" } ?: "No watch yet: tap to look again ${t.exception?.message ?: ""}"
            Log.i(TAG, "find: $link"); stage.invalidate()
        }
    }
    override fun onMessageReceived(e: MessageEvent) {
        when (e.path) {
            Wire.PING -> {
                messages.sendMessage(e.sourceNodeId, Wire.PONG, e.data.also { it[Wire.BT] = if (Settings.Global.getInt(contentResolver, Settings.Global.BLUETOOTH_ON, 0) != 0) 1 else 2 }) // First, so drawing never adds to the delay.
                val p = Wire.ping(e.data); crown = p.crown; tilt = p.tilt; pings++; watch = e.sourceNodeId
                if (p.play && SystemClock.uptimeMillis() - buzzAt >= Wire.BUZZ_EVERY_MS) tap()
            }
            Wire.CROWN -> { crown = Wire.crown(e.data); watch = e.sourceNodeId; Log.i(TAG, "CROWN $crown") }
            Wire.FELT -> { val ms = (SystemClock.elapsedRealtimeNanos() - Wire.time(e.data)) / 1e6; taps += ms; Log.i(TAG, "TAP %.1f ms".format(ms)) }
        }
        stage.invalidate()
    }
    private fun tap() { val to = watch; if (to == null) find() else { buzzAt = SystemClock.uptimeMillis(); messages.sendMessage(to, Wire.TAP, Wire.time(SystemClock.elapsedRealtimeNanos())).addOnFailureListener { Log.i(TAG, "TAP failed ${it.message}"); find() } } }

    private inner class Stage(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_DOWN) tap(); return true }
        override fun onDraw(g: Canvas) {
            g.drawColor(Color.rgb(18, 22, 34)); val w = width.toFloat(); val h = height.toFloat(); val r = w * .06f; val span = w - 2 * r
            var x = (crown * 0.05f + 0.5f) % 2f; if (x < 0) x += 2f; if (x > 1f) x = 2f - x // Bounces between the edges.
            p.color = Color.rgb(50, 60, 80); g.drawRect(r, h / 2 - 3, w - r, h / 2 + 3, p)
            p.color = Color.rgb(255, 190, 70); g.drawCircle(r + x * span, h / 2 + tilt * 12, r, p)
            p.color = Color.WHITE; p.textSize = w * .045f
            val last = taps.lastOrNull()?.let { "Last tap: %.0f ms there and back".format(it) } ?: "Tap to buzz the watch"
            listOf(link, "$pings messages from the watch", last).forEachIndexed { i, s -> g.drawText(s, w / 2, h * .15f + i * w * .07f, p) }
        }
    }
    private companion object { const val TAG = "PalsSpike" }
}
