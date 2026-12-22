package jp.smdlab.puckphone.host

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a tracked thing is by the time it is drawn, though its poses arrive late and seldomer than the frames: moved
 * and turned on as fast as it went over its last few poses. Nearly at rest it is left where it was seen, so the poses'
 * own shake is not made larger. Times are ms of any one clock. On one thread only.
 */
class PoseLead {
    private class Sample(val timeMs: Long, val pose: Rigid)

    private val samples = ArrayDeque<Sample>()
    /** m/s, in the world. */
    private var velocity = DoubleArray(3)
    /** rad/s about each of the thing's own axes. */
    private var spin = DoubleArray(3)

    fun clear() {
        samples.clear()
        velocity = DoubleArray(3)
        spin = DoubleArray(3)
    }

    /** A new pose, when it arrived: not one repeated until the next. */
    fun add(timeMs: Long, pose: Rigid) {
        val last = samples.lastOrNull()
        if (last != null && timeMs <= last.timeMs) return
        // Lost for a while, or taken for something elsewhere: how it moved before says nothing now
        if (last != null && (timeMs - last.timeMs > MAX_GAP_MS || isJump(last, timeMs, pose))) clear()
        samples.addLast(Sample(timeMs, pose))
        while (samples.size > 2 && timeMs - samples[1].timeMs >= SPAN_MS) samples.removeFirst()
        measure()
    }

    /** The pose at [timeMs], after the last one that arrived; null before any. */
    fun at(timeMs: Long): Rigid? {
        val last = samples.lastOrNull() ?: return null
        val s = (timeMs - last.timeMs).coerceIn(0, MAX_LEAD_MS) / MS_PER_S
        val move = share(length(velocity), SLOW_M_PER_S, FAST_M_PER_S) * s
        val turn = share(length(spin), SLOW_RAD_PER_S, FAST_RAD_PER_S) * s
        if (move == 0.0 && turn == 0.0) return last.pose
        val turned = last.pose * turnBy(DoubleArray(3) { spin[it] * turn })
        return Rigid(turned.rotation, DoubleArray(3) { last.pose.translation[it] + velocity[it] * move })
    }

    private fun measure() {
        val from = samples.first()
        val to = samples.last()
        val s = (to.timeMs - from.timeMs) / MS_PER_S
        if (s <= 0.0) return
        velocity = DoubleArray(3) { (to.pose.translation[it] - from.pose.translation[it]) / s }
        spin = turnVector(from.pose.inverse() * to.pose).let { v -> DoubleArray(3) { v[it] / s } }
    }

    private fun isJump(last: Sample, timeMs: Long, pose: Rigid): Boolean {
        val (metres, degrees) = last.pose.differenceTo(pose).let { it[0] to it[1] }
        val s = (timeMs - last.timeMs) / MS_PER_S
        return metres / s > MAX_M_PER_S || degrees / s > MAX_DEG_PER_S
    }

    companion object {
        /** The speed is taken over at least this long: over two poses alone it is mostly their shake. */
        const val SPAN_MS = 60L
        /** Beyond this the guess is worse than waiting. */
        const val MAX_LEAD_MS = 150L
        const val MAX_GAP_MS = 200L
        /** Up to the slow speed nothing is led, from the fast one on all of it. */
        const val SLOW_M_PER_S = 0.02
        const val FAST_M_PER_S = 0.06
        val SLOW_RAD_PER_S = Math.toRadians(8.0)
        val FAST_RAD_PER_S = Math.toRadians(25.0)
        /** Faster than a hand moves the puck. */
        private const val MAX_M_PER_S = 4.0
        private const val MAX_DEG_PER_S = 1500.0
        private const val MS_PER_S = 1000.0
        private const val TINY = 1e-9

        private fun share(speed: Double, slow: Double, fast: Double) = ((speed - slow) / (fast - slow)).coerceIn(0.0, 1.0)

        private fun length(v: DoubleArray) = sqrt(v.sumOf { it * it })

        /** A turn as its axis times its angle (rad), the short way round. */
        private fun turnVector(r: Rigid): DoubleArray {
            val q = r.quaternion().let { q -> if (q[3] < 0) DoubleArray(4) { -q[it] } else q }
            val half = acos(q[3].coerceIn(-1.0, 1.0))
            val scale = if (half < TINY) 2.0 else 2 * half / sin(half)
            return DoubleArray(3) { q[it] * scale }
        }

        private fun turnBy(v: DoubleArray): Rigid {
            val angle = length(v)
            if (angle < TINY) return Rigid.IDENTITY
            val k = sin(angle / 2) / angle
            return Rigid.fromQuaternion(v[0] * k, v[1] * k, v[2] * k, cos(angle / 2), DoubleArray(3))
        }
    }
}
