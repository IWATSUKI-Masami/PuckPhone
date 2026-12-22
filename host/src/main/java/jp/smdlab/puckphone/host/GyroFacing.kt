package jp.smdlab.puckphone.host

/**
 * Which way the puck's face is turned, by the puck's own turn sensor: at once, smooth, and right also in the seconds
 * when the system takes a pattern film for turned by tens of degrees. The film's poses only say how the sensor's fixed
 * axes lie in the world, which hardly changes; those that disagree with gravity, or suddenly with the ones before, are
 * left out. While the two do not go together (a film that is not on the puck, or stuck on another way round) there is
 * no answer, and the film's own turn is to be used. On one thread only.
 */
class GyroFacing(private val sensorToFace: Rigid = GyroAxes.AURA_FRONT) {
    /** The sensor's fixed axes in the world (a turn only), once enough poses agree. */
    private var fixedToWorld: Rigid? = null
    private var agreedMs = 0L
    private var lastMs = 0L

    /** Poses in a row that agree with each other but not with [fixedToWorld]. */
    private var candidate: Rigid? = null
    private var candidates = 0

    fun clear() {
        fixedToWorld = null
        forgetCandidate()
    }

    /** A new pose of the film, and the sensor as it was when the film was seen so. */
    fun add(timeMs: Long, faceToWorld: Rigid, sensor: Rigid) {
        val seen = turnOf(faceToWorld * sensorToFace) * sensor.inverse()
        // While the film is out of sight nothing disagrees
        if (timeMs - lastMs > MAX_GAP_MS) agreedMs += timeMs - lastMs
        lastMs = timeMs
        val used = fixedToWorld
        if (used != null && timeMs - agreedMs > LOST_MS) fixedToWorld = null
        if (GyroAxes.upErrorDeg(faceToWorld, sensorToFace, sensor) > MAX_UP_ERROR_DEG) return forgetCandidate()
        if (used != null && used.differenceTo(seen)[1] <= MAX_OFF_DEG) {
            fixedToWorld = PoseHistory.between(used, seen, SMOOTHING)
            agreedMs = timeMs
            return forgetCandidate()
        }
        consider(timeMs, seen)
    }

    /** The face in the world turned as the sensor is now, its centre as in [faceToWorld]; null while not known. */
    fun turned(faceToWorld: Rigid, sensorNow: Rigid): Rigid? {
        val fixed = fixedToWorld ?: return null
        return Rigid((fixed * sensorNow * sensorToFace.inverse()).rotation, faceToWorld.translation)
    }

    private fun consider(timeMs: Long, seen: Rigid) {
        val before = candidate?.takeIf { it.differenceTo(seen)[1] <= MAX_OFF_DEG }
        candidates = if (before == null) 1 else candidates + 1
        val now = if (before == null) seen else PoseHistory.between(before, seen, 1.0 / candidates)
        candidate = now
        // Something in use is given up only for what has held for long
        if (candidates < (if (fixedToWorld == null) FIRST_POSES else OTHER_POSES)) return
        fixedToWorld = now
        agreedMs = timeMs
        forgetCandidate()
    }

    private fun forgetCandidate() {
        candidate = null
        candidates = 0
    }

    companion object {
        /** A right pose is within about 3° of gravity while the puck moves; the wrong ones were off by 30 and more. */
        const val MAX_UP_ERROR_DEG = 8.0
        const val MAX_OFF_DEG = 10.0
        /** Of each new pose: over about a second the poses' own shake is gone. */
        const val SMOOTHING = 0.04
        const val FIRST_POSES = 8
        /** About 5 s at 28 a second, as the system was seen to be wrong for up to 4 s: gravity cannot tell a wrong heading. */
        const val OTHER_POSES = 140
        /** Longer than the system was seen to be wrong (4 s). */
        const val LOST_MS = 6000L
        private const val MAX_GAP_MS = 200L

        private fun turnOf(r: Rigid) = Rigid(r.rotation, DoubleArray(3))
    }
}
