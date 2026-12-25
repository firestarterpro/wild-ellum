package com.firestarterpro.metroplexpals

import java.nio.ByteBuffer

/** THROWAWAY link speed test. What the watch and phone say to each other; used by both. */
object Wire {
    const val PING = "/spike/ping"    // watch -> phone, sent straight back as PONG
    const val PONG = "/spike/pong"
    const val CROWN = "/spike/crown"  // watch -> phone, the crown's running total
    const val TAP = "/spike/tap"      // phone -> watch: buzz, then answer with FELT
    const val FELT = "/spike/felt"
    const val LEFT = "/spike/left"    // phone -> watch: the phone app left the screen, so silence is not a lost message
    const val WATCH = "pals_spike_watch"
    const val PHONE = "pals_spike_phone"
    const val BUZZ_EVERY_MS = 3000L
    const val BT = 25 // Byte of a ping where the phone writes its Bluetooth state: 1 on, 2 off.

    class Ping(val run: Int, val seq: Int, val sentNs: Long, val crown: Float, val tilt: Float, val play: Boolean)

    /** 32 bytes, about what a real game would send. */
    fun ping(p: Ping): ByteArray = ByteBuffer.allocate(32).putInt(p.run).putInt(p.seq).putLong(p.sentNs).putFloat(p.crown).putFloat(p.tilt).put(if (p.play) 1 else 0).array()
    fun ping(b: ByteArray): Ping = ByteBuffer.wrap(b).run { Ping(getInt(), getInt(), getLong(), getFloat(), getFloat(), get() == 1.toByte()) }
    fun crown(v: Float): ByteArray = ByteBuffer.allocate(4).putFloat(v).array()
    fun crown(b: ByteArray): Float = ByteBuffer.wrap(b).getFloat()
    fun time(ns: Long): ByteArray = ByteBuffer.allocate(8).putLong(ns).array()
    fun time(b: ByteArray): Long = ByteBuffer.wrap(b).getLong()
}
