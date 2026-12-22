package jp.smdlab.puckphone.host

import kotlin.math.PI
import kotlin.math.abs

/**
 * Takes the hand tracking's shake out of the finger cursor, so a key can be aimed at: smoothed much while the finger
 * is slow and little while it moves fast (the 1€ filter, Casiez et al. 2012). Plain Kotlin; px and ms.
 */
class SteadyCursor(private val minCutoffHz: Double = MIN_CUTOFF_HZ, private val beta: Double = BETA) {

    private class Axis(var value: Double, var speed: Double = 0.0)

    private var x: Axis? = null
    private var y: Axis? = null
    private var lastMs = 0L

    /** The finger is gone: the next place is taken as it is. */
    fun reset() {
        x = null
        y = null
    }

    /** The steadied place for the finger seen at ([rawX], [rawY]). */
    fun next(t: Long, rawX: Float, rawY: Float): Pair<Float, Float> {
        val ax = x
        val ay = y
        val dt = (t - lastMs) / MS_PER_S
        if (ax == null || ay == null || dt > MAX_GAP_S) {
            x = Axis(rawX.toDouble())
            y = Axis(rawY.toDouble())
            lastMs = t
            return rawX to rawY
        }
        if (dt <= 0.0) return ax.value.toFloat() to ay.value.toFloat()
        lastMs = t
        return step(ax, rawX.toDouble(), dt).toFloat() to step(ay, rawY.toDouble(), dt).toFloat()
    }

    private fun step(axis: Axis, raw: Double, dt: Double): Double {
        axis.speed += weight(SPEED_CUTOFF_HZ, dt) * ((raw - axis.value) / dt - axis.speed)
        axis.value += weight(minCutoffHz + beta * abs(axis.speed), dt) * (raw - axis.value)
        return axis.value
    }

    /** How much of the new value a low-pass at [cutoffHz] takes over [dt] seconds. */
    private fun weight(cutoffHz: Double, dt: Double): Double {
        val tau = 1.0 / (2 * PI * cutoffHz)
        return 1.0 / (1.0 + tau / dt)
    }

    companion object {
        const val MIN_CUTOFF_HZ = 1.5
        /** Hz per px/s. */
        const val BETA = 0.01
        private const val SPEED_CUTOFF_HZ = 1.0
        private const val MAX_GAP_S = 0.3
        private const val MS_PER_S = 1000.0
    }
}
