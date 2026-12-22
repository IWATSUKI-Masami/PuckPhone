package jp.smdlab.puckphone.host

import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Where the space screen goes: just above the tracked puck ([abovePuck]), or, called to the eyes ([inFrontOf]),
 * some way along the gaze, a little below it. Upright and turned (about y only) to face the head; null where the
 * inputs give no place. Pure geometry in the activity space (y up, metres).
 */
object SpaceHome {

    /** The place's centre and its turn about y (degrees: 0 faces +z). */
    class Place(val x: Float, val y: Float, val z: Float, val turnDeg: Float) {
        val isFinite get() = x.isFinite() && y.isFinite() && z.isFinite() && turnDeg.isFinite()
    }

    /**
     * In front of a head at ([hx], [hy], [hz]) looking along ([fx], [fy], [fz]) (need not be of unit length); null
     * for no direction. Looking straight up or down, the panel still turns to the head's last horizontal heading.
     */
    fun inFrontOf(hx: Float, hy: Float, hz: Float, fx: Float, fy: Float, fz: Float,
        distanceM: Float = DISTANCE_M, belowGazeM: Float = BELOW_GAZE_M): Place? {
        val length = sqrt(fx * fx + fy * fy + fz * fz)
        if (!(length > 1e-6f)) return null
        val ux = fx / length
        val uy = fy / length
        val uz = fz / length
        // Facing the head: the panel's +z is the gaze reversed, kept level
        val turn = if (ux * ux + uz * uz < 1e-6f) 0f else Math.toDegrees(atan2(-ux, -uz).toDouble()).toFloat()
        return Place(hx + ux * distanceM, hy + uy * distanceM - belowGazeM, hz + uz * distanceM, turn).takeIf { it.isFinite }
    }

    /**
     * Just above a puck whose screen's centre is at ([px], [py], [pz]): the screen's bottom edge [ABOVE_PUCK_M] over
     * it, for a screen [heightM] high, upright and turned to a head at ([hx], [hz]) (its height does not matter).
     */
    fun abovePuck(px: Float, py: Float, pz: Float, hx: Float, hz: Float, heightM: Float): Place? {
        val dx = hx - px
        val dz = hz - pz
        val turn = if (dx * dx + dz * dz < 1e-6f) 0f else Math.toDegrees(atan2(dx, dz).toDouble()).toFloat()
        return Place(px, py + ABOVE_PUCK_M + heightM / 2, pz, turn).takeIf { it.isFinite }
    }

    /**
     * How large (its largest side) a model asked for at [askedM] stands where the space screen is: over the puck, or
     * dragged from there, it is made small as the screen is there, or it would fill the view.
     */
    fun modelSizeM(askedM: Float, isNearHand: Boolean): Float = if (isNearHand) minOf(askedM, ON_PUCK_MODEL_M) else askedM

    const val DISTANCE_M = 0.9f
    /** Over the puck, a model is no larger than this. */
    const val ON_PUCK_MODEL_M = 0.18f
    /** Over the puck, the screen is this wide: near the hand, a little wider than a tablet. */
    const val ON_PUCK_WIDTH_M = 0.28f
    /** From the puck screen's centre to the space screen's bottom edge, up. */
    const val ABOVE_PUCK_M = 0.09f
    /** Content a little below the line of sight is easier to look at (and AURA's view is narrow). */
    const val BELOW_GAZE_M = 0.08f
}
