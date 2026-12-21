package jp.smdlab.puckphone.host

import kotlin.math.sqrt

/**
 * Takes the touch points one by one: the index fingertip (the glasses' hand tracking, which looks right on the
 * finger) resting on a target of the film, while the camera tracks the film, gives a pair of points in the head's
 * axes for that target: where the tracking puts it, and where the finger says it is. With every target taken,
 * [fitCamera] puts the camera on the head (and corrects the lens's focal length) so the first comes onto the second.
 *
 * The fingertip joint lies inside the finger, about [fingerRadiusM] above the film, so the point taken is moved that
 * far into the face. A target is taken once the finger and the puck have both stayed still near it for [HOLD_MS]; with
 * needsPad, only if the trackpad under the film also felt the finger since it came near the target ([padFelt]), so a
 * finger only hovering near it is not taken (the pad sends events only while the finger moves on it).
 * The targets are touched [rounds] times, the puck held somewhere else each round: points at several distances and
 * places tell a turn from a shift, so the fit can stand for the whole eye alignment, not only the last place. Plain
 * Kotlin, fed by the activity every frame and whenever the trackpad feels the finger.
 */
class FingerTouch(
    /** The targets on the face, in metres from its centre (x right, y down, on the film). */
    private val targetsOnFace: List<DoubleArray>,
    private val fingerRadiusM: Double = FINGER_RADIUS_M,
    val rounds: Int = 1,
    /** A fingertip farther than this from the target (as the tracking puts it) is not on it. */
    private val nearM: Double = NEAR_M,
    /**
     * A hold counts only if the trackpad felt the finger ([padFelt]). Off on AURA: its pad's events did not reach the
     * app reliably, and a finger held still within [nearM] is taken without them.
     */
    private val needsPad: Boolean = false,
) {
    init {
        require(targetsOnFace.isNotEmpty() && rounds >= 1) { "needs targets and at least one round" }
        require(nearM > 0.0) { "nearM must be positive: $nearM" }
    }

    /** What one frame did. */
    sealed interface Step {
        /**
         * The finger is not yet taken on [target] (its index on the film); [distanceM]: the nearest fingertip's
         * distance to it (null: no fingertip seen); [held]: how far through the hold it is, 0 to 1; [needsPad]: held
         * still long enough, but the trackpad has not felt the finger (it hovers, or the nail is not on the film).
         */
        class Waiting(val target: Int, val distanceM: Double?, val held: Float = 0f, val needsPad: Boolean = false) : Step

        /** [target] was taken; [offsetM]: from where the tracking put it to where the finger was (head's axes). */
        class Took(val target: Int, val offsetM: DoubleArray) : Step

        /** Every target is taken (and stays so). */
        data object Done : Step
    }

    private class Sample(val timeMs: Long, val finger: DoubleArray, val tracked: DoubleArray)

    /** Where the tracking (uncorrected) and the finger put each target taken, in the head's axes. */
    private val tracked = ArrayList<DoubleArray>()
    private val touched = ArrayList<DoubleArray>()
    /** The frames of the last [HOLD_MS] with the fingertip near the target, without a break. */
    private val window = ArrayDeque<Sample>()
    /** Since when the finger has been near the target and still; null while it is not. */
    private var nearSinceMs: Long? = null
    /**
     * Since when the finger has been near the target, still or not; null once it has not been for [NEAR_GRACE_MS]
     * (a frame or two without the fingertip, or a gap in the frames, does not end it).
     */
    private var approachedMs: Long? = null
    /** When the finger was last near the target. */
    private var lastNearMs: Long? = null
    /** When the trackpad last felt the finger (the frames' clock); null since the last target taken. */
    private var padFeltMs: Long? = null
    /**
     * Where the finger was for the target last taken, until it leaves by [LEAVE_M]: a finger still resting there is
     * not taken again for the next target (within [nearM] of it too while the camera's place is a guess).
     */
    private var leftOn: DoubleArray? = null

    /** How many touches are taken, over all rounds; [touchCount] when done. */
    val taken: Int
        get() = tracked.size

    val touchCount: Int
        get() = targetsOnFace.size * rounds

    /** The target to touch now (its index on the film), and the round (from 0). */
    val next: Int
        get() = taken % targetsOnFace.size

    val round: Int
        get() = taken / targetsOnFace.size

    val isDone: Boolean
        get() = taken >= touchCount

    /** The trackpad under the film felt the finger at [timeMs] (the frames' clock). */
    fun padFelt(timeMs: Long) {
        // The finger still on the target just taken: its feel is of leaving it, not of the next
        if (leftOn != null) return
        padFeltMs = maxOf(padFeltMs ?: timeMs, timeMs)
    }

    /**
     * One frame: [faceToHead] is the tracking's face, as the camera and the calibration in use put it;
     * [fingertips] the index fingertips seen, in the head's axes (any hand).
     */
    fun sample(timeMs: Long, faceToHead: Rigid, fingertips: List<DoubleArray>): Step {
        if (isDone) return Step.Done
        val target = next
        val shown = faceToHead.apply(targetsOnFace[target])
        // The face's z points into the puck: the finger's surface point is the joint moved that way by the finger's radius
        val into = DoubleArray(3) { faceToHead.rotation[it * 3 + 2] }
        val onFilm = fingertips.map { tip -> DoubleArray(3) { tip[it] + into[it] * fingerRadiusM } }
        val finger = onFilm.minByOrNull { PointFit.squaredDistance(it, shown) }
        val distance = finger?.let { sqrt(PointFit.squaredDistance(it, shown)) }
        leftOn?.let { last -> if (finger == null || PointFit.squaredDistance(finger, last) > LEAVE_M * LEAVE_M) leftOn = null }
        // A gap in the frames (the puck not seen) breaks the hold: it is to be seen still throughout
        val gap = window.isNotEmpty() && timeMs - window.last().timeMs > MAX_GAP_MS
        val near = finger != null && distance != null && distance <= nearM && leftOn == null
        if (near) {
            if (approachedMs == null) approachedMs = timeMs
            lastNearMs = timeMs
        } else if (lastNearMs?.let { timeMs - it > NEAR_GRACE_MS } != false) {
            approachedMs = null
        }
        if (!near || gap) {
            nearSinceMs = null
            window.clear()
            return Step.Waiting(target, distance)
        }
        val since = nearSinceMs ?: timeMs.also { nearSinceMs = it }
        window.addLast(Sample(timeMs, finger, shown))
        while (window.first().timeMs < timeMs - HOLD_MS) window.removeFirst()
        if (!still(window)) {
            // Moving: the hold starts again from the samples still in the window
            nearSinceMs = window.first().timeMs
            return Step.Waiting(target, distance)
        }
        val held = ((timeMs - since).toFloat() / HOLD_MS).coerceIn(0f, 1f)
        if (timeMs - since < HOLD_MS) return Step.Waiting(target, distance, held)
        // The pad felt the finger since it came near this target (or just before): a feel of the finger leaving the
        // last target, then hovering here, does not count
        val felt = padFeltMs?.let { feel -> approachedMs?.let { feel >= it - PAD_BEFORE_MS } } == true
        if (needsPad && !felt) return Step.Waiting(target, distance, held, needsPad = true)

        val fingerMean = PointFit.centroid(window.map { it.finger })
        val trackedMean = PointFit.centroid(window.map { it.tracked })
        tracked += trackedMean
        touched += fingerMean
        window.clear()
        nearSinceMs = null
        approachedMs = null
        lastNearMs = null
        padFeltMs = null
        // A new round's puck is held somewhere else: nothing to leave there
        leftOn = if (next == 0) null else fingerMean
        return Step.Took(target, DoubleArray(3) { fingerMean[it] - trackedMean[it] })
    }

    /** The rigid move from where the tracking put the targets to where the finger was (null until all are taken). */
    fun fit(): PointFit.Result? = if (!isDone) null else PointFit.rigid(tracked, touched)

    /**
     * The camera on the head from every target taken, the tracking having used [cameraToHead]; with [fitDepthScale],
     * also the factor for the lens's focal lengths ([CameraFit]). Null until all are taken, or when they do not fix it.
     */
    fun fitCamera(cameraToHead: Rigid, fitDepthScale: Boolean): CameraFit.Result? =
        if (!isDone) null else CameraFit.fit(cameraToHead, tracked, touched, fitDepthScale)

    private fun still(samples: List<Sample>): Boolean {
        fun spread(points: List<DoubleArray>): Double {
            val c = PointFit.centroid(points)
            return points.maxOf { sqrt(PointFit.squaredDistance(it, c)) }
        }
        return spread(samples.map { it.finger }) <= STILL_M && spread(samples.map { it.tracked }) <= STILL_M
    }

    companion object {
        /** About half an index fingertip's thickness. */
        const val FINGER_RADIUS_M = 0.006
        /** A fingertip farther than this from the target is not on it (the targets are 35 mm or more apart). */
        const val NEAR_M = 0.02
        /**
         * [NEAR_M] while the camera on the head is still a generic guess (the head's centre, about 3 cm from the
         * camera): the tracking then puts the targets a few cm from where they are (what the touches are to find), so a
         * finger on its target looked 17-40 mm off it on the device. Wider than the targets' spacing: a finger left on a
         * target taken is not taken again until it moves off, and the user touches them in order (a wrong one fails
         * the fit's check).
         */
        const val NEAR_GENERIC_M = 0.05
        /** Resting this long on a target (still, the pad having felt the finger) takes it. */
        const val HOLD_MS = 600L
        /**
         * The pad's feel counts from when the finger came near the target, or this little before it. The pad sends
         * events only while a finger moves on it, so a finger laid on the film is felt as it is laid and not while it
         * rests; counted from the hold's start instead, the feel was lost whenever the hand tracking's shake moved
         * that start later.
         */
        const val PAD_BEFORE_MS = 300L
        /** The finger counts as having stayed near a target through this long away (the hand tracking drops a frame). */
        const val NEAR_GRACE_MS = 400L
        /** Frames further apart than this break a hold. */
        const val MAX_GAP_MS = 200L
        /** After a target is taken, the finger has left it once it is this far from where it rested. */
        const val LEAVE_M = 0.01
        /** Still: every sample within this of the mean (the hand tracking shakes by a few mm). */
        const val STILL_M = 0.004
    }
}
