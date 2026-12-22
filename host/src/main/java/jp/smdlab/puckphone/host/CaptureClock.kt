package jp.smdlab.puckphone.host

/** Puts a camera frame's time on the elapsed-realtime clock (the motion sensors'), which stops at no sleep. */
object CaptureClock {
    /** A frame older than this when it arrives, or from the future: its time is on some other clock. */
    const val MAX_AGE_NANOS = 500_000_000L

    /**
     * What a frame shows is this much later than its stamp (the exposure and the reading of the rows). Measured on AURA
     * on 2026-12-22: the puck's turns by the camera fit those by its gyro best 30 to 40 ms after the stamp.
     */
    const val SHOWN_AFTER_STAMP_NANOS = 35_000_000L

    /**
     * When what a frame stamped [stampNanos] shows was so, as elapsed realtime; null when its time cannot be right.
     * [onRealtime]: the camera says its stamps are elapsed realtime; else they are taken as [monotonicNowNanos]'s
     * clock (System.nanoTime, as most such cameras').
     */
    fun taken(stampNanos: Long, onRealtime: Boolean, realtimeNowNanos: Long, monotonicNowNanos: Long): Long? {
        val stamped = if (onRealtime) stampNanos else stampNanos + (realtimeNowNanos - monotonicNowNanos)
        if (realtimeNowNanos - stamped !in 0..MAX_AGE_NANOS) return null
        return minOf(stamped + SHOWN_AFTER_STAMP_NANOS, realtimeNowNanos)
    }
}
