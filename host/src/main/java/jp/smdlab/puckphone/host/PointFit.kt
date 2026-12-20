package jp.smdlab.puckphone.host

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The rigid transform that best maps one set of points onto another (least squares), by Horn's closed form:
 * the rotation is the quaternion of the largest eigenvalue of a 4 x 4 symmetric matrix of the points' spread.
 */
object PointFit {

    /** [rigid] maps the "from" points to the "to" points, with this root mean square distance left over. */
    class Result(val rigid: Rigid, val rmsM: Double)

    /**
     * The best [Rigid] with rigid.apply(from[i]) close to to[i]; null with fewer than three pairs, or when the
     * "from" points lie on a line (the turn about it is then unknown).
     */
    fun rigid(from: List<DoubleArray>, to: List<DoubleArray>): Result? {
        require(from.size == to.size) { "the two sets differ in size" }
        if (from.size < MIN_POINTS || !spansPlane(from)) return null
        val a0 = centroid(from)
        val b0 = centroid(to)
        // s[i][j] = sum of (a - a0)[i] (b - b0)[j]
        val s = Array(3) { DoubleArray(3) }
        for (k in from.indices) {
            for (i in 0 until 3) for (j in 0 until 3) s[i][j] += (from[k][i] - a0[i]) * (to[k][j] - b0[j])
        }
        val n = arrayOf(
            doubleArrayOf(s[0][0] + s[1][1] + s[2][2], s[1][2] - s[2][1], s[2][0] - s[0][2], s[0][1] - s[1][0]),
            doubleArrayOf(s[1][2] - s[2][1], s[0][0] - s[1][1] - s[2][2], s[0][1] + s[1][0], s[2][0] + s[0][2]),
            doubleArrayOf(s[2][0] - s[0][2], s[0][1] + s[1][0], -s[0][0] + s[1][1] - s[2][2], s[1][2] + s[2][1]),
            doubleArrayOf(s[0][1] - s[1][0], s[2][0] + s[0][2], s[1][2] + s[2][1], -s[0][0] - s[1][1] + s[2][2]),
        )
        val (values, vectors) = symmetricEigen(n)
        val best = values.indices.maxBy { values[it] }
        val q = DoubleArray(4) { vectors[it][best] } // (w, x, y, z)
        val turn = Rigid.fromQuaternion(q[1], q[2], q[3], q[0], DoubleArray(3))
        val turned = turn.apply(a0)
        val fit = Rigid(turn.rotation, DoubleArray(3) { b0[it] - turned[it] })
        val rms = sqrt(from.indices.sumOf { k -> squaredDistance(fit.apply(from[k]), to[k]) } / from.size)
        return Result(fit, rms)
    }

    fun centroid(points: List<DoubleArray>): DoubleArray = DoubleArray(3) { i -> points.sumOf { it[i] } / points.size }

    fun squaredDistance(a: DoubleArray, b: DoubleArray): Double = (0 until 3).sumOf { (a[it] - b[it]) * (a[it] - b[it]) }

    /** Some three of the points make a triangle of at least [MIN_AREA_M2] (twice its area, as a cross product). */
    private fun spansPlane(points: List<DoubleArray>): Boolean {
        for (i in points.indices) for (j in i + 1 until points.size) for (k in j + 1 until points.size) {
            val u = DoubleArray(3) { points[j][it] - points[i][it] }
            val v = DoubleArray(3) { points[k][it] - points[i][it] }
            val c = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            if (sqrt(c.sumOf { it * it }) >= MIN_AREA_M2) return true
        }
        return false
    }

    /** Eigenvalues and eigenvectors (as columns) of a small symmetric matrix, by cyclic Jacobi rotations. */
    private fun symmetricEigen(m: Array<DoubleArray>): Pair<DoubleArray, Array<DoubleArray>> {
        val size = m.size
        val a = Array(size) { m[it].copyOf() }
        val v = Array(size) { i -> DoubleArray(size) { j -> if (i == j) 1.0 else 0.0 } }
        repeat(MAX_SWEEPS) {
            var off = 0.0
            for (p in 0 until size) for (q in p + 1 until size) off += a[p][q] * a[p][q]
            if (off < EIGEN_TOLERANCE) return DoubleArray(size) { a[it][it] } to v
            for (p in 0 until size) for (q in p + 1 until size) {
                if (abs(a[p][q]) < EIGEN_TOLERANCE) continue
                val theta = (a[q][q] - a[p][p]) / (2 * a[p][q])
                val t = (if (theta >= 0) 1.0 else -1.0) / (abs(theta) + sqrt(theta * theta + 1))
                val c = 1 / sqrt(t * t + 1)
                val sn = t * c
                for (k in 0 until size) {
                    val akp = a[k][p]
                    val akq = a[k][q]
                    a[k][p] = c * akp - sn * akq
                    a[k][q] = sn * akp + c * akq
                }
                for (k in 0 until size) {
                    val apk = a[p][k]
                    val aqk = a[q][k]
                    a[p][k] = c * apk - sn * aqk
                    a[q][k] = sn * apk + c * aqk
                }
                for (k in 0 until size) {
                    val vkp = v[k][p]
                    val vkq = v[k][q]
                    v[k][p] = c * vkp - sn * vkq
                    v[k][q] = sn * vkp + c * vkq
                }
            }
        }
        return DoubleArray(size) { a[it][it] } to v
    }

    private const val MIN_POINTS = 3
    /** A 10 x 10 mm triangle (twice its area): smaller, the hand tracking's few mm of noise could set the turn. */
    private const val MIN_AREA_M2 = 1e-4
    private const val MAX_SWEEPS = 50
    private const val EIGEN_TOLERANCE = 1e-24
}
