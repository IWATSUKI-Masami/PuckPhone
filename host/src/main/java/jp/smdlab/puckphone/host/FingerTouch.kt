package jp.smdlab.puckphone.host

import kotlin.math.sqrt

/**
 * Takes the touch points one by one: the index fingertip (the glasses' hand tracking, which looks right on the
 * finger) resting on a target of the film, while the camera tracks the film, gives a pair of points in the head's
 * axes for that target: where the tracking puts it, and where the finger says it is. With every target taken,
 * [fitCamera] puts the camera on the head (and corrects the lens's focal length) so the first comes onto the second.
 *
 * The fingertip joint lies inside the finger, about [fingerRadiusM] above the film, so the point taken is moved that
 * far into the face. A target is taken once the finger and the puck have both stayed still near it for [holdMs].
 * The targets are touched [rounds] times, the puck held somewhere else each round: points at several distances
 * and places tell a turn from a shift, so the fit can stand for the whole eye alignment, not only the last place.
 * Plain Kotlin, fed by the activity every frame.
 */
class FingerTouch(
    /** The targets on the face, in metres from its centre (x right, y down, on the film). */
    private val targetsOnFace: List<DoubleArray>,
    private val fingerRadiusM: Double = FINGER_RADIUS_M,
    private val holdMs: Long = HOLD_MS,
    val rounds: Int = 1,
    /**
     * For a round's first target: a fingertip farther than this from it (as the tracking puts it) is not on it.
     * The round's later targets are looked for where the touches before showed them to be, within [NEAR_M].
     */
    private val firstNearM: Double = NEAR_M,
) {
    init {
        require(targetsOnFace.isNotEmpty() && rounds >= 1) { "needs targets and at least one round" }
        require(firstNearM > 0.0) { "firstNearM must be positive: $firstNearM" }
    }

    /** What one frame did. */
    sealed interface Step {
        /**
         * The finger is not yet resting on [target] (its index on the film); [distanceM]: the nearest fingertip's distance to it
         * (null: no fingertip seen); [held]: how far through the hold it is, 0 to 1.
         */
        class Waiting(val target: Int, val distanceM: Double?, val held: Float = 0f) : Step

        /** [target] was taken; [offsetM]: from where the tracking put it to where the finger was (head's axes). */
        class Took(val target: Int, val offsetM: DoubleArray) : Step

        /** Every target is taken (and stays so). */
        data object Done : Step
    }

    private class Sample(val timeMs: Long, val finger: DoubleArray, val tracked: DoubleArray)

    /** Where the tracking (uncorrected) and the finger put each target taken, in the head's axes. */
    private val tracked = ArrayList<DoubleArray>()
    private val touched = ArrayList<DoubleArray>()
    private val window = ArrayDeque<Sample>()
    /**
     * From where the tracking put the round's last target taken to where the finger was (head's axes); null at a
     * round's start. The puck stays put through a round, so the next target is off by about as much.
     */
    private var roundOffset: DoubleArray? = null
    /** Since when the finger has been near the target without a break; null while it is not. */
    private var nearSinceMs: Long? = null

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
        // Where the finger should rest: the round's touches so far tell how far off the tracking puts the targets
        val offset = roundOffset
        val expected = if (offset == null) shown else DoubleArray(3) { shown[it] + offset[it] }
        val near = if (offset == null) firstNearM else NEAR_M
        val finger = onFilm.minByOrNull { PointFit.squaredDistance(it, expected) }
        val distance = finger?.let { sqrt(PointFit.squaredDistance(it, expected)) }
        if (finger == null || distance == null || distance > near) {
            nearSinceMs = null
            window.clear()
            return Step.Waiting(target, distance)
        }
        val since = nearSinceMs ?: timeMs.also { nearSinceMs = it }
        window.addLast(Sample(timeMs, finger, shown))
        while (window.first().timeMs < timeMs - holdMs) window.removeFirst()
        if (!still(window)) {
            // Moving: the hold starts again from the samples still in the window
            nearSinceMs = window.first().timeMs
            return Step.Waiting(target, distance)
        }
        if (timeMs - since < holdMs) return Step.Waiting(target, distance, ((timeMs - since).toFloat() / holdMs).coerceIn(0f, 1f))

        val fingerMean = PointFit.centroid(window.map { it.finger })
        val trackedMean = PointFit.centroid(window.map { it.tracked })
        tracked += trackedMean
        touched += fingerMean
        window.clear()
        nearSinceMs = null
        val took = DoubleArray(3) { fingerMean[it] - trackedMean[it] }
        roundOffset = if (next == 0) null else took
        return Step.Took(target, took)
    }

    /** The rigid move from where the tracking put the targets to where the finger was (null until all are taken). */
    fun fit(): PointFit.Result? = if (!isDone) null else PointFit.rigid(tracked, touched)

    /**
     * The camera on the head from every target taken, the tracking having used [cameraToHead]; with [fitDepthScale],
     * also the factor for the lens's focal lengths ([CameraFit]). Null until all are taken, or when they do not fix it.
     */
    fun fitCamera(cameraToHead: Rigid, fitDepthScale: Boolean): CameraFit.Result? =
        if (!isDone) null else CameraFit.fit(cameraToHead, tracked, touched, fitDepthScale)

    private fun still(samples: Collection<Sample>): Boolean {
        fun spread(points: List<DoubleArray>): Double {
            val c = PointFit.centroid(points)
            return points.maxOf { sqrt(PointFit.squaredDistance(it, c)) }
        }
        return spread(samples.map { it.finger }) <= STILL_M && spread(samples.map { it.tracked }) <= STILL_M
    }

    companion object {
        /** About half an index fingertip's thickness. */
        const val FINGER_RADIUS_M = 0.006
        /** Resting this long on a target takes it. */
        const val HOLD_MS = 600L
        /** A fingertip farther than this from the target is not on it (the targets are 35 mm or more apart). */
        const val NEAR_M = 0.02
        /**
         * For a round's first target while the camera on the head is still a generic guess (the head's centre, about
         * 3 cm from the camera): the tracking then puts the targets a few cm from where they are (what the touches are
         * to find), so a finger on its target looked 17-40 mm off it on the device. The round's later targets are
         * looked for within [NEAR_M] of where the first showed them to be, so a finger left on a target taken is not
         * taken again for its neighbour 35 mm away.
         */
        const val NEAR_GENERIC_M = 0.05
        /** Still: every sample within this of the mean (the hand tracking shakes by a few mm). */
        const val STILL_M = 0.004
    }
}
