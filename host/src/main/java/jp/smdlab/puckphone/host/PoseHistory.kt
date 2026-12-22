package jp.smdlab.puckphone.host

/**
 * The last [KEPT_NANOS] of a pose that arrives in samples (the head's, or the puck's gyro turn), to ask where it was
 * when a camera frame was taken. Times are the elapsed-realtime clock's, ns. Safe to fill and read on different threads.
 */
class PoseHistory(private val maxGapNanos: Long = MAX_GAP_NANOS) {
    private class Sample(val timeNanos: Long, val pose: Rigid)

    private val samples = ArrayDeque<Sample>()

    /** Samples must come in order: one no later than the last is dropped. */
    @Synchronized
    fun add(timeNanos: Long, pose: Rigid) {
        if (samples.isNotEmpty() && timeNanos <= samples.last().timeNanos) return
        samples.addLast(Sample(timeNanos, pose))
        // The one before the window is kept, so a time at its start is still between two
        while (samples.size > 2 && samples[1].timeNanos < timeNanos - KEPT_NANOS) samples.removeFirst()
    }

    @Synchronized
    fun clear() = samples.clear()

    /**
     * The pose at [timeNanos], between the samples around it; the nearer of the two when they are more than
     * [maxGapNanos] apart. Outside the samples, the nearest one if no further than that; else null.
     */
    @Synchronized
    fun at(timeNanos: Long): Rigid? {
        val first = samples.firstOrNull() ?: return null
        val last = samples.last()
        if (timeNanos <= first.timeNanos) return first.pose.takeIf { first.timeNanos - timeNanos <= maxGapNanos }
        if (timeNanos >= last.timeNanos) return last.pose.takeIf { timeNanos - last.timeNanos <= maxGapNanos }
        val next = samples.indexOfLast { it.timeNanos <= timeNanos } + 1
        val before = samples[next - 1]
        val after = samples[next]
        val gap = after.timeNanos - before.timeNanos
        val part = (timeNanos - before.timeNanos).toDouble() / gap
        if (gap > maxGapNanos) return if (part < 0.5) before.pose else after.pose
        return between(before.pose, after.pose, part)
    }

    /** The newest pose, if it is no older than [maxAgeNanos] at [timeNanos]. */
    @Synchronized
    fun newest(timeNanos: Long, maxAgeNanos: Long): Rigid? =
        samples.lastOrNull()?.takeIf { timeNanos - it.timeNanos <= maxAgeNanos }?.pose

    companion object {
        const val KEPT_NANOS = 1_000_000_000L
        const val MAX_GAP_NANOS = 100_000_000L

        /** [part] of the way from [a] to [b] (0 to 1): straight, and the short way round. For small turns. */
        fun between(a: Rigid, b: Rigid, part: Double): Rigid {
            val p = a.quaternion()
            val q = b.quaternion()
            val sign = if ((0 until 4).sumOf { p[it] * q[it] } < 0) -1 else 1
            val m = DoubleArray(4) { p[it] * (1 - part) + sign * q[it] * part }
            val t = DoubleArray(3) { a.translation[it] * (1 - part) + b.translation[it] * part }
            return Rigid.fromQuaternion(m[0], m[1], m[2], m[3], t)
        }
    }
}
