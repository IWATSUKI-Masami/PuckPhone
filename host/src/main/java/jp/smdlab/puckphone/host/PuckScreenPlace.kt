package jp.smdlab.puckphone.host

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Where the puck screen is shown, frame by frame: on the puck while it is seen; just lost, where it was, faint
 * ([HOLD_MS]: most losses are short); then floating before the eyes, a little below the gaze, large enough to read;
 * and smoothly back on the puck when it is seen again. Floating it stands still in the room, and comes along only when
 * the head has been turned away for a while. At the start it is unseen until the puck is found or [START_MS] is over:
 * the tracking takes a second or two, and the screen would show up before the eyes only to leave for the puck. In the activity space; times are uptime in ms.
 */
class PuckScreenPlace {

    /** A place to show the screen at: its centre and facing, how wide, and how opaque. */
    data class Shown(val pose: Pose, val widthM: Float, val alpha: Float = 1f)

    /** A way from one place to the next, starting at [startMs]. */
    private class Glide(val from: Shown, val startMs: Long, val lengthMs: Long) {
        fun to(target: Shown, nowMs: Long): Shown {
            val t = ((nowMs - startMs).toFloat() / lengthMs).coerceIn(0f, 1f)
            if (t >= 1f) return target
            val eased = t * t * (3f - 2f * t)
            return Shown(Pose.lerp(from.pose, target.pose, eased), from.widthM + (target.widthM - from.widthM) * eased,
                from.alpha + (target.alpha - from.alpha) * eased)
        }

        fun isOver(nowMs: Long) = nowMs - startMs >= lengthMs
    }

    private var shown: Shown? = null
    private var glide: Glide? = null
    /** When the puck was lost, or null while it is seen. */
    private var lostMs: Long? = null
    /** Where the screen was when the puck was lost. */
    private var held: Shown? = null
    /** Where it floats, once it does. */
    private var floating: Shown? = null
    /** Since when the head has looked away from the floating screen. */
    private var awayMs: Long? = null

    val isFloating: Boolean get() = floating != null

    /** Forgets everything: the next puck seen has the screen at once. */
    fun reset() {
        shown = null
        glide = null
        lostMs = null
        held = null
        floating = null
        awayMs = null
    }

    /**
     * The place in this frame; null while neither the puck nor the head has been seen.
     * @param turn how the floating screen is turned from facing the eyes (an open folio case is held turned)
     */
    fun next(nowMs: Long, onPuck: Shown?, head: Pose?, turn: Quaternion = Quaternion.Identity): Shown? {
        val target = if (onPuck != null) returned(nowMs, onPuck) else lost(nowMs, head)?.let {
            if (isFloating) it.copy(pose = Pose(it.pose.translation, it.pose.rotation * turn)) else it
        }
        shown = target?.let { glide?.to(it, nowMs) ?: it }
        if (glide?.isOver(nowMs) == true) glide = null
        return shown
    }

    private fun returned(nowMs: Long, onPuck: Shown): Shown {
        if (lostMs != null) {
            lostMs = null
            held = null
            floating = null
            awayMs = null
            startGlide(nowMs, RETURN_MS)
        }
        return onPuck
    }

    private fun lost(nowMs: Long, head: Pose?): Shown? {
        val since = lostMs ?: nowMs.also {
            lostMs = it
            held = shown?.copy(alpha = FAINT)
            startGlide(it, FADE_MS)
        }
        if (head == null) awayMs = null // where it looks is not known: counted afresh
        val before = floating
        if (before != null) {
            if (head != null && hasLookedAway(nowMs, before, head)) {
                awayMs = null
                startGlide(nowMs, FLOAT_MS)
                floating = beforeEyes(head) ?: before
            }
            return floating
        }
        val stays = held
        if (stays == null && nowMs - since < START_MS) return head?.let(::beforeEyes)?.copy(alpha = 0f)
        if (head == null || (stays != null && nowMs - since < HOLD_MS)) return stays
        val place = beforeEyes(head) ?: return stays
        startGlide(nowMs, FLOAT_MS)
        floating = place
        return place
    }

    private fun startGlide(nowMs: Long, lengthMs: Long) {
        glide = shown?.takeIf { it.alpha > 0f }?.let { Glide(it, nowMs, lengthMs) } // unseen, it need not travel
    }

    /** The screen has been out of the middle of the view, or left behind, for [AWAY_MS]. */
    private fun hasLookedAway(nowMs: Long, at: Shown, head: Pose): Boolean {
        val place = beforeEyes(head) ?: return false
        val isAway = (place.pose.translation - at.pose.translation).length > AWAY_M
        if (!isAway) {
            awayMs = null
            return false
        }
        val since = awayMs ?: nowMs.also { awayMs = it }
        return nowMs - since >= AWAY_MS
    }

    private fun beforeEyes(head: Pose): Shown? {
        val h = head.translation
        val gaze = head.rotation * Vector3(0f, 0f, -1f)
        val at = SpaceHome.inFrontOf(h.x, h.y, h.z, gaze.x, gaze.y, gaze.z, DISTANCE_M, BELOW_GAZE_M) ?: return null
        val dx = h.x - at.x
        val dy = h.y - at.y
        val dz = h.z - at.z
        // Turned, then tipped, so that the screen looks straight at the eyes
        val tip = -Math.toDegrees(atan2(dy, sqrt(dx * dx + dz * dz)).toDouble()).toFloat()
        val facing = Quaternion.fromAxisAngle(UP, at.turnDeg) * Quaternion.fromAxisAngle(RIGHT, tip)
        return Shown(Pose(Vector3(at.x, at.y, at.z), facing), FLOATING_WIDTH_M)
    }

    companion object {
        /** Beyond the tracker's own patience ([PuckFollower.FRESH_MS]). */
        const val HOLD_MS = 1000L
        const val RETURN_MS = 250L
        const val START_MS = 3000L
        const val FAINT = 0.45f
        /** Within easy reach of the eyes, and as wide there as the puck looks at arm's length and a little more. */
        const val DISTANCE_M = 0.55f
        /** The screen (about 0.20 m high there) is wholly below the gaze, so it covers nothing looked at. */
        const val BELOW_GAZE_M = 0.13f
        const val FLOATING_WIDTH_M = 0.09f
        private const val FADE_MS = 200L
        private const val FLOAT_MS = 450L
        /** Turning the head by about 26°, at [DISTANCE_M]. */
        private const val AWAY_M = 0.25f
        private const val AWAY_MS = 800L
        private val UP = Vector3(0f, 1f, 0f)
        private val RIGHT = Vector3(1f, 0f, 0f)
    }
}
