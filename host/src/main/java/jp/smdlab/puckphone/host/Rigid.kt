package jp.smdlab.puckphone.host

import kotlin.math.sqrt

/**
 * A rigid transform: x' = [rotation] (3 x 3, row by row) x + [translation], in metres.
 * "AToB" maps points in A's axes to B's. (As AuraCalib's, which measures the transforms used here.)
 */
class Rigid(val rotation: DoubleArray, val translation: DoubleArray) {
    init {
        require(rotation.size == 9 && translation.size == 3)
    }

    fun apply(p: DoubleArray): DoubleArray = DoubleArray(3) { i ->
        rotation[i * 3] * p[0] + rotation[i * 3 + 1] * p[1] + rotation[i * 3 + 2] * p[2] + translation[i]
    }

    /** This after [first]: maps [first]'s source to this one's target. */
    operator fun times(first: Rigid): Rigid {
        val r = DoubleArray(9) { k ->
            val i = k / 3
            val j = k % 3
            rotation[i * 3] * first.rotation[j] + rotation[i * 3 + 1] * first.rotation[3 + j] + rotation[i * 3 + 2] * first.rotation[6 + j]
        }
        return Rigid(r, apply(first.translation))
    }

    /** The reverse transform: maps this one's target back to its source. */
    fun inverse(): Rigid {
        val rt = DoubleArray(9) { k -> rotation[(k % 3) * 3 + k / 3] }
        val t = DoubleArray(3) { i -> -(rt[i * 3] * translation[0] + rt[i * 3 + 1] * translation[1] + rt[i * 3 + 2] * translation[2]) }
        return Rigid(rt, t)
    }

    /** How far [other] is from this one: the distance between their origins (m) and the angle between their axes (°). */
    fun differenceTo(other: Rigid): DoubleArray {
        val d = sqrt((0 until 3).sumOf { (translation[it] - other.translation[it]).let { v -> v * v } })
        val relative = inverse() * other
        val trace = relative.rotation[0] + relative.rotation[4] + relative.rotation[8]
        return doubleArrayOf(d, Math.toDegrees(kotlin.math.acos(((trace - 1) / 2).coerceIn(-1.0, 1.0))))
    }

    /** The top three rows of the 4 x 4, row by row (as [fromRows] reads them). */
    fun rows(): List<Double> = (0 until 3).flatMap { i -> listOf(rotation[i * 3], rotation[i * 3 + 1], rotation[i * 3 + 2], translation[i]) }

    /** The rotation as a unit quaternion (x, y, z, w), as Jetpack XR's Pose takes it. */
    fun quaternion(): DoubleArray {
        val r = rotation
        val trace = r[0] + r[4] + r[8]
        val q = when {
            trace > 0 -> {
                val s = sqrt(trace + 1) * 2
                doubleArrayOf((r[7] - r[5]) / s, (r[2] - r[6]) / s, (r[3] - r[1]) / s, s / 4)
            }
            r[0] > r[4] && r[0] > r[8] -> {
                val s = sqrt(1 + r[0] - r[4] - r[8]) * 2
                doubleArrayOf(s / 4, (r[1] + r[3]) / s, (r[2] + r[6]) / s, (r[7] - r[5]) / s)
            }
            r[4] > r[8] -> {
                val s = sqrt(1 + r[4] - r[0] - r[8]) * 2
                doubleArrayOf((r[1] + r[3]) / s, s / 4, (r[5] + r[7]) / s, (r[2] - r[6]) / s)
            }
            else -> {
                val s = sqrt(1 + r[8] - r[0] - r[4]) * 2
                doubleArrayOf((r[2] + r[6]) / s, (r[5] + r[7]) / s, s / 4, (r[3] - r[1]) / s)
            }
        }
        val n = sqrt(q.sumOf { it * it })
        return DoubleArray(4) { q[it] / n }
    }

    companion object {
        val IDENTITY = Rigid(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0), DoubleArray(3))

        /** From a unit quaternion (x, y, z, w), as Jetpack XR's Pose gives it. */
        fun fromQuaternion(x: Double, y: Double, z: Double, w: Double, translation: DoubleArray): Rigid {
            val n = sqrt(x * x + y * y + z * z + w * w)
            require(n > 0) { "zero quaternion" }
            val a = x / n
            val b = y / n
            val c = z / n
            val d = w / n
            return Rigid(doubleArrayOf(
                1 - 2 * (b * b + c * c), 2 * (a * b - c * d), 2 * (a * c + b * d),
                2 * (a * b + c * d), 1 - 2 * (a * a + c * c), 2 * (b * c - a * d),
                2 * (a * c - b * d), 2 * (b * c + a * d), 1 - 2 * (a * a + b * b),
            ), translation.copyOf())
        }

        /** The top three rows of a 4 x 4, row by row (as AuraCalib's provider gives them); null when not a rotation. */
        fun fromRows(m: List<Double>): Rigid? {
            if (m.size < ROWS_3x4 || m.any { !it.isFinite() }) return null
            val r = DoubleArray(9) { m[(it / 3) * 4 + it % 3] }
            val orthonormal = (0 until 3).all { i ->
                (0 until 3).all { j ->
                    val dot = (0 until 3).sumOf { k -> r[k * 3 + i] * r[k * 3 + j] }
                    kotlin.math.abs(dot - if (i == j) 1.0 else 0.0) < TOLERANCE
                }
            }
            val det = r[0] * (r[4] * r[8] - r[5] * r[7]) - r[1] * (r[3] * r[8] - r[5] * r[6]) + r[2] * (r[3] * r[7] - r[4] * r[6])
            if (!orthonormal || kotlin.math.abs(det - 1) > TOLERANCE) return null
            return Rigid(r, doubleArrayOf(m[3], m[7], m[11]))
        }

        private const val ROWS_3x4 = 12
        private const val TOLERANCE = 0.01
    }
}
