package jp.smdlab.puckphone.host

import kotlin.math.acos

/**
 * How the turn sensor's axes lie on a face of the puck, found by comparing its turns with the camera's: of the 24 ways
 * to lay one set of axes along another, the one by which both saw the same turns. Until one stands out, [sensorToFace]
 * is [start] (null: the sensor is not to be used). It keeps checking: another way that stands out takes over, and
 * when the one in use no longer explains the turns (a sensor that does not turn with the puck) it is null. On one thread only.
 *
 * With R the face in the world and G the sensor in its own fixed axes, R0⁻¹ R1 = S (G0⁻¹ G1) S⁻¹.
 */
class GyroAxes(start: Rigid? = null) {
    private var from: Sighting? = null
    /** For each way: the angles left between the camera's turns and the sensor's, summed (°), older ones fading. */
    private var left = DoubleArray(WAYS.size)
    private var turned = 0.0
    private var turns = 0

    private class Sighting(val timeNanos: Long, val face: Rigid, val sensor: Rigid)

    /** The sensor's axes in the face's (a turn only), once found. */
    val sensorToFace: Rigid?
        get() = inUse?.let { WAYS[it] }
    private var inUse: Int? = start?.let { s -> WAYS.indices.minBy { WAYS[it].differenceTo(s)[1] } }

    /** The part of the puck's turning the sensor leaves unexplained, by the best way (0: none); null before any turn. */
    val unexplained: Double?
        get() = if (turned > 0) left.min() / turned else null

    /** The face and the sensor at the same moment, from a frame whose pose is certain. */
    fun add(timeNanos: Long, faceToWorld: Rigid, sensor: Rigid) {
        val a = from
        val now = Sighting(timeNanos, faceToWorld, sensor)
        if (a == null || timeNanos - a.timeNanos !in 0..MAX_APART_NANOS) {
            from = now
            return
        }
        val byCamera = turnOf(a.face.inverse() * faceToWorld)
        val bySensor = turnOf(a.sensor.inverse() * sensor)
        val angle = maxOf(angleDeg(byCamera), angleDeg(bySensor))
        if (angle < MIN_TURN_DEG) return
        from = now
        left = DoubleArray(WAYS.size) { i ->
            left[i] * FADE + byCamera.differenceTo(WAYS[i] * bySensor * WAYS[i].inverse())[1]
        }
        turned = turned * FADE + angle
        turns++
        decide()
    }

    private fun decide() {
        val best = left.indices.minBy { left[it] }
        val second = left.indices.filter { it != best }.minOf { left[it] }
        // Turns about one axis alone fit several ways as well: wait for others
        val found = turns >= MIN_TURNS && left[best] < MAX_UNEXPLAINED * turned && second - left[best] > MIN_LEAD * turned
        val used = inUse
        if (found) inUse = best
        // A few bad sightings do not undo what was found; turns that nothing explains do
        else if (used != null && turns >= MIN_TURNS && left[used] > LOST_UNEXPLAINED * turned) inUse = null
    }

    companion object {
        /** Large against the camera's own error of a degree or two. */
        const val MIN_TURN_DEG = 12.0
        /** Further apart than this, the sensor's own drift could count. */
        const val MAX_APART_NANOS = 2_000_000_000L
        const val MIN_TURNS = 6
        const val MAX_UNEXPLAINED = 0.3
        const val LOST_UNEXPLAINED = 0.6
        const val MIN_LEAD = 0.2

        /** On AURA's puck, front film (measured 2026-12-22, within a degree): as a phone's, x right, y up, z out of the face. */
        val AURA_FRONT = Rigid(doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0), DoubleArray(3))
        private const val FADE = 0.95

        /** The 24 turns that lay axes along axes. */
        val WAYS: List<Rigid> = run {
            val orders = listOf(listOf(0, 1, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(0, 2, 1), listOf(2, 1, 0), listOf(1, 0, 2))
            orders.flatMapIndexed { n, order ->
                val parity = if (n < 3) 1 else -1
                (0 until 8).mapNotNull { bits ->
                    val signs = (0 until 3).map { if (bits shr it and 1 == 0) 1 else -1 }
                    if (signs.reduce(Int::times) != parity) return@mapNotNull null
                    Rigid(DoubleArray(9) { k -> if (order[k / 3] == k % 3) signs[k / 3].toDouble() else 0.0 }, DoubleArray(3))
                }
            }
        }

        /** The face turned as the sensor did [from] one moment [to] another, its centre staying where it was. */
        fun turned(faceToWorld: Rigid, sensorToFace: Rigid, from: Rigid, to: Rigid): Rigid =
            faceToWorld * (sensorToFace * turnOf(from.inverse() * to) * sensorToFace.inverse())

        /**
         * How far (°) the world's up (its y) by the pose is from up by the sensor (the z of its fixed axes, as
         * Android's rotation vectors have it).
         */
        fun upErrorDeg(faceToWorld: Rigid, sensorToFace: Rigid, sensor: Rigid): Double {
            val up = turnOf(faceToWorld * sensorToFace * sensor.inverse()).apply(doubleArrayOf(0.0, 0.0, 1.0))
            return Math.toDegrees(acos(up[1].coerceIn(-1.0, 1.0)))
        }

        private fun turnOf(r: Rigid) = Rigid(r.rotation, DoubleArray(3))
        private fun angleDeg(r: Rigid) = Rigid.IDENTITY.differenceTo(r)[1]
    }
}
