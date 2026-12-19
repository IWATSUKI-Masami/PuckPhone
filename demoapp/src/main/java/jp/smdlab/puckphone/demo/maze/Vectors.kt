package jp.smdlab.puckphone.demo.maze

import kotlin.math.sqrt

/** A point or direction on the board, in cells: x to the right, y down. */
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    operator fun unaryMinus() = Vec2(-x, -y)
    infix fun dot(o: Vec2) = x * o.x + y * o.y
    val length: Float get() = sqrt(x * x + y * y)
    fun isFinite() = x.isFinite() && y.isFinite()

    fun normalizedOr(fallback: Vec2): Vec2 {
        val l = length
        return if (l > EPSILON) this * (1f / l) else fallback
    }

    companion object {
        val ZERO = Vec2(0f, 0f)
        private const val EPSILON = 1e-6f
    }
}

/** A vector in the puck's frame: x to the right of the screen, y down the screen, z out of the screen. */
data class Vec3(val x: Float, val y: Float, val z: Float)

/** A straight wall on the board, of no thickness. */
data class Segment(val a: Vec2, val b: Vec2) {
    /** The point of the segment nearest to p. */
    fun closestPoint(p: Vec2): Vec2 {
        val ab = b - a
        val lengthSq = ab dot ab
        if (lengthSq <= 0f) return a
        val t = ((p - a) dot ab) / lengthSq
        return a + ab * t.coerceIn(0f, 1f)
    }
}
