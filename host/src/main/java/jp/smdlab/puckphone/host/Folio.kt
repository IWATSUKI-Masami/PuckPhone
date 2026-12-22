package jp.smdlab.puckphone.host

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A folio case: a cover hinged at the puck's left edge, a second screen when opened, like a book
 * whose right page is the puck. Pure geometry, in the puck screen panel's frame (x right, y up,
 * z out of the screen toward the eyes, metres, the panel's centre at the origin).
 */
object Folio {

    /** Where the cover's screen panel sits, relative to the puck's: its centre and its turn about y. */
    data class CoverPose(val x: Float, val z: Float, val turnDeg: Float) {
        /** The turn as a quaternion (x, y, z, w) about the y axis. */
        fun rotation(): FloatArray = turnAboutY(turnDeg)
    }

    /**
     * The cover opened [openingDeg] (180 flat beside the puck, 90 standing, 0 closed over it): it turns
     * about the hinge, [gapM] left of the puck's edge, toward the eyes (+z) as it closes.
     */
    fun coverPose(openingDeg: Float, puckWidthM: Float, coverWidthM: Float, gapM: Float): CoverPose {
        val turn = 180f - openingDeg.coerceIn(0f, 180f)
        val a = Math.toRadians(turn.toDouble())
        val hinge = -puckWidthM / 2 - gapM
        val half = coverWidthM / 2
        // The cover's centre is half its width left of the hinge, turned with it: R_y(a) (-half, 0, 0)
        return CoverPose(x = (hinge - half * cos(a)).toFloat(), z = (half * sin(a)).toFloat(), turnDeg = turn)
    }

    /**
     * How the hand holding the case turns it, about y, so the eyes look into the open book: half the
     * cover's fold the other way. The hinge is on the long left edge, so without this the cover would
     * be seen edge-on at 90 degrees. (Once the case is tracked, its real pose replaces this.)
     */
    fun holdTurnDeg(openingDeg: Float): Float = -(180f - openingDeg.coerceIn(0f, 180f)) / 2

    /** A turn about y as a quaternion (x, y, z, w). */
    fun turnAboutY(degrees: Float): FloatArray {
        val half = Math.toRadians(degrees / 2.0)
        return floatArrayOf(0f, sin(half).toFloat(), 0f, cos(half).toFloat())
    }

    /**
     * The opening angle from the poses of the puck's face film and the cover's inside film (in any one frame):
     * 180 less the angle between their normals, so 180 opened flat (both face up), 0 closed (facing each other).
     * Unsigned: a cover bent back past flat reads as less than 180, as a cover the other side of flat would.
     */
    fun openingDeg(faceToX: Rigid, coverToX: Rigid): Float {
        // Each film's z axis, the rotation's third column
        val f = doubleArrayOf(faceToX.rotation[2], faceToX.rotation[5], faceToX.rotation[8])
        val c = doubleArrayOf(coverToX.rotation[2], coverToX.rotation[5], coverToX.rotation[8])
        val cos = (f[0] * c[0] + f[1] * c[1] + f[2] * c[2]).coerceIn(-1.0, 1.0)
        return (180.0 - Math.toDegrees(kotlin.math.acos(cos))).toFloat()
    }

    /**
     * How far the cover's film is from lying along the hinge as the puck's does (°): the angle between their long
     * axes, which the hinge keeps parallel at every opening. Large: a pose the wrong way, or a film stuck otherwise.
     */
    fun offHingeDeg(faceToX: Rigid, coverToX: Rigid): Float {
        val cos = (0 until 3).sumOf { faceToX.rotation[it * 3 + 1] * coverToX.rotation[it * 3 + 1] }.coerceIn(-1.0, 1.0)
        return Math.toDegrees(kotlin.math.acos(cos)).toFloat()
    }

    /** More than this off the hinge, the cover's angle is not used. */
    const val MAX_OFF_HINGE_DEG = 25f

    /** Below this the cover is (nearly) closed over the puck: its screen is not shown. */
    const val SHOWN_FROM_DEG = 15f

    /**
     * The opening angle until the cover's tracking exists: a button steps it through [STOPS], and
     * it moves there at [SPEED_DEG_PER_S], as a hand would open the case.
     */
    class Dial(start: Float = STOPS.first()) {
        var openingDeg = start
            private set
        var targetDeg = start
            private set
        private var stop = 0

        /** The next stop: flat, partly open, standing, nearly closed, closed, and flat again. */
        fun next(): Float {
            stop = (stop + 1) % STOPS.size
            targetDeg = STOPS[stop]
            return targetDeg
        }

        /** The cover seen at [deg]: the angle follows it (a little smoothed against the tracking's shake). */
        fun follow(deg: Float): Boolean {
            val next = openingDeg + (deg.coerceIn(0f, 180f) - openingDeg) * FOLLOW_PART
            if (abs(next - openingDeg) < 0.05f) return false
            openingDeg = next
            targetDeg = next
            // The button then goes on from the stop nearest the cover
            stop = STOPS.indices.minByOrNull { abs(STOPS[it] - next) } ?: stop
            return true
        }

        /** Moves toward the target for [seconds]; true when the angle changed. */
        fun advance(seconds: Float): Boolean {
            val left = targetDeg - openingDeg
            if (left == 0f) return false
            val step = SPEED_DEG_PER_S * seconds.coerceIn(0f, MAX_STEP_S)
            openingDeg = if (abs(left) <= step) targetDeg else openingDeg + step * Math.signum(left)
            return true
        }
    }

    val STOPS = floatArrayOf(180f, 120f, 90f, 30f, 0f)
    const val SPEED_DEG_PER_S = 120f
    /** Each sighting of the cover moves the angle this part of the way to it. */
    const val FOLLOW_PART = 0.4f
    /** A long pause (the activity was in the background) does not jump the cover. */
    private const val MAX_STEP_S = 0.1f
}
