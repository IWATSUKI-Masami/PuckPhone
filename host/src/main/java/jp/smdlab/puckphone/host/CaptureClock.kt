package jp.smdlab.puckphone.host

/** Puts a camera frame's time on the elapsed-realtime clock (the motion sensors'), which stops at no sleep. */
object CaptureClock {
    /** A frame older than this when it arrives, or from the future: its time is on some other clock. */
    const val MAX_AGE_NANOS = 500_000_000L

    /**
     * When a frame stamped [stampNanos] was taken, as elapsed realtime; null when its time cannot be right.
     * [onRealtime]: the camera says its stamps are elapsed realtime; else they are taken as [monotonicNowNanos]'s
     * clock (System.nanoTime, as most such cameras').
     */
    fun taken(stampNanos: Long, onRealtime: Boolean, realtimeNowNanos: Long, monotonicNowNanos: Long): Long? {
        val taken = if (onRealtime) stampNanos else stampNanos + (realtimeNowNanos - monotonicNowNanos)
        return taken.takeIf { realtimeNowNanos - it in 0..MAX_AGE_NANOS }
    }
}
