package jp.smdlab.puckphone.host

import kotlin.math.sqrt

/**
 * Takes the touch points one by one: the index fingertip (the glasses' hand tracking, which looks right on the
 * finger) resting on a target of the film, while the camera tracks the film, gives a pair of points in the head's
 * axes for that target: where the tracking puts it, and where the finger says it is. With every target taken,
 * [fitCamera] puts the camera on the head (and corrects the lens's focal length) so the first comes onto the second.
 *
 * The fingertip joint lies inside the finger, about [fingerRadiusM] above the film, so the point taken is moved that
 * far into the face. A target is taken when the finger, laid on the film (the trackpad under it feels it), is lifted
 * ([tap], with when it touched): the finger is where it last rested still near the target while touching, so the
 * touch's start and the lift are left out, and a finger only hovering near a target is never taken. The targets are touched [rounds] times, the puck held somewhere else each
 * round: points at several distances and places tell a turn from a shift, so the fit can stand for the whole eye
 * alignment, not only the last place. Plain Kotlin, fed by the activity every frame and on every lift.
 */
class FingerTouch(
    /** The targets on the face, in metres from its centre (x right, y down, on the film). */
    private val targetsOnFace: List<DoubleArray>,
    private val fingerRadiusM: Double = FINGER_RADIUS_M,
    val rounds: Int = 1,
    /** A fingertip farther than this from the target (as the tracking puts it) is not on it. */
    private val nearM: Double = NEAR_M,
) {
    init {
        require(targetsOnFace.isNotEmpty() && rounds >= 1) { "needs targets and at least one round" }
        require(nearM > 0.0) { "nearM must be positive: $nearM" }
    }

    /** What one frame or lift did. */
    sealed interface Step {
        /**
         * The finger is to rest on [target] (its index on the film) and lift; [distanceM]: the nearest fingertip's
         * distance to it (null: no fingertip seen).
         */
        class Waiting(val target: Int, val distanceM: Double?) : Step

        /** [target] was taken; [offsetM]: from where the tracking put it to where the finger was (head's axes). */
        class Took(val target: Int, val offsetM: DoubleArray) : Step

        /** A lift took nothing: the finger had not rested still near [target] while touching. */
        class Missed(val target: Int, val why: Miss) : Step

        /** Every target is taken (and stays so). */
        data object Done : Step
    }

    enum class Miss {
        /** No fingertip near the target while touching. */
        NOT_NEAR,
        /** Near it, but never still for [STILL_MS] (or the puck moved meanwhile). */
        MOVING,
    }

    private class Sample(val timeMs: Long, val finger: DoubleArray, val tracked: DoubleArray)

    /** Where the tracking (uncorrected) and the finger put each target taken, in the head's axes. */
    private val tracked = ArrayList<DoubleArray>()
    private val touched = ArrayList<DoubleArray>()
    /** The frames of the last [KEEP_MS] with a fingertip near the target to touch now. */
    private val recent = ArrayDeque<Sample>()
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
        if (finger != null && distance != null && distance <= nearM && leftOn == null) recent.addLast(Sample(timeMs, finger, shown))
        while (recent.isNotEmpty() && recent.first().timeMs < timeMs - KEEP_MS) recent.removeFirst()
        return Step.Waiting(target, distance)
    }

    /**
     * The finger touched the film at [sinceMs] and lifted at [timeMs] (the frames' clock): takes the target where it
     * last rested still near it for [STILL_MS] while touching, within [KEEP_MS] before the lift.
     */
    fun tap(timeMs: Long, sinceMs: Long = timeMs - KEEP_MS): Step {
        if (isDone) return Step.Done
        val target = next
        // Frames may have stopped (the puck not seen) since the last sample: only the touch's own last moments count
        val from = maxOf(sinceMs, timeMs - KEEP_MS)
        val before = recent.filter { it.timeMs in from..timeMs }
        if (before.isEmpty()) return Step.Missed(target, Miss.NOT_NEAR)
        val rest = lastRest(before)?.takeIf { it.last().timeMs >= timeMs - REST_BEFORE_TAP_MS }
            ?: return Step.Missed(target, Miss.MOVING)
        val fingerMean = PointFit.centroid(rest.map { it.finger })
        val trackedMean = PointFit.centroid(rest.map { it.tracked })
        tracked += trackedMean
        touched += fingerMean
        recent.clear()
        // A new round's puck is held somewhere else: nothing to leave there
        leftOn = if (next == 0) null else fingerMean
        return Step.Took(target, DoubleArray(3) { fingerMean[it] - trackedMean[it] })
    }

    /** The latest stretch of [STILL_MS] in [samples] (oldest first) with the finger and the puck still; null if none. */
    private fun lastRest(samples: List<Sample>): List<Sample>? {
        for (end in samples.indices.reversed()) {
            val endMs = samples[end].timeMs
            val startMs = endMs - STILL_MS
            if (samples.first().timeMs > startMs) return null // not that long seen near the target any more
            val stretch = samples.subList(0, end + 1).filter { it.timeMs >= startMs }
            if (stretch.size >= MIN_REST_SAMPLES && still(stretch)) return stretch
        }
        return null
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
         * finger on its target looked 17-40 mm off it on the device. Wider than the targets' spacing: nothing is taken
         * until the finger is lifted from the film, so the user touches them in order (a wrong one fails the fit's check).
         */
        const val NEAR_GENERIC_M = 0.05
        /** The finger rests this long before the lift (the hand tracking's samples over it are averaged). */
        const val STILL_MS = 300L
        /** Rests are looked for this far back before the lift. */
        const val KEEP_MS = 1500L
        /** The rest must end this soon before the lift (lifting the finger takes about this long). */
        const val REST_BEFORE_TAP_MS = 500L
        /** After a target is taken, the finger has left it once it is this far from where it rested. */
        const val LEAVE_M = 0.01
        /** Still: every sample within this of the mean (the hand tracking shakes by a few mm). */
        const val STILL_M = 0.004
        /** A rest needs this many frames, so one or two do not make it. */
        private const val MIN_REST_SAMPLES = 5
    }
}
