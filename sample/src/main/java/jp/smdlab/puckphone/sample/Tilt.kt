package jp.smdlab.puckphone.sample

import kotlin.math.atan2
import kotlin.math.hypot

/** How far the puck leans, degrees: [right] with its right edge down, [near] with its lower edge down. */
data class Tilt(val right: Float, val near: Float) {

    val label: String get() = "%.0f°".format(hypot(right, near))

    operator fun minus(zero: Tilt) = Tilt(right - zero.right, near - zero.near)

    companion object {
        val FLAT = Tilt(0f, 0f)

        /** From gravity in the puck's screen frame: x right, y down the screen, z out of it (lying flat: -z). */
        fun of(x: Float, y: Float, z: Float): Tilt {
            val side = hypot(x, y)
            if (side == 0f) return FLAT
            // The whole lean, shared out by its direction: steady upright too, where each side's own angle is not
            val lean = Math.toDegrees(atan2(side, -z).toDouble()).toFloat()
            return Tilt(lean * x / side, lean * y / side)
        }
    }
}
