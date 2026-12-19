package jp.smdlab.puckphone.demo.maze

import kotlin.math.ceil
import kotlin.math.max

/** The steel ball on the board: position and velocity in cells and cells per second. */
data class Ball(
    val position: Vec2,
    val velocity: Vec2 = Vec2.ZERO,
    /** Held still by the floor and the walls it leans on. */
    val resting: Boolean = true,
)

/** How the ball feels. Distances are in cells. */
data class BallSettings(
    val radius: Float = 0.3f,
    /** Part of the speed into a wall that comes back after a hit. */
    val restitution: Float = 0.35f,
    /** Slower than this into a wall (cells/s), the ball does not bounce but stops against it, so it can rest there. */
    val bounceThreshold: Float = 0.5f,
    /** Rolling resistance as a part of the board's gravity: a ball at rest stays on a board tilted less than this. */
    val rollingResistance: Float = 0.08f,
    /** Slower than this (cells/s), the ball may come to rest. */
    val restSpeed: Float = 0.05f,
    /** A resting ball starts again only when pushed this much harder than the resistance. */
    val wakeFactor: Float = 1.5f,
    /** The ball moves at most this part of its radius per sub-step, so it cannot pass through a wall. */
    val maxStepOfRadius: Float = 0.25f,
)

/** One step of the ball, and the hardest hit on a wall during it (cells/s into the wall; 0 if none). */
data class StepResult(val ball: Ball, val impactSpeed: Float)

/**
 * A heavy steel ball rolling on the tilted board, ported from TekkyuAR's BallSimulation to 2D:
 * the tilt's in-plane gravity pushes it, a rolling resistance slows it and holds it still on a
 * nearly level board, and walls stop it and bounce it back a little.
 */
object BallPhysics {
    private const val CONTACT_SLOP = 0.02f // cells: this close to a wall counts as touching it
    private const val MAX_SUB_STEPS = 64

    /**
     * @param acceleration in-plane gravity of the board, cells/s²
     * @param gravity the board's full (scaled) gravity, cells/s²; the rolling resistance is a part of it
     */
    fun step(
        ball: Ball,
        acceleration: Vec2,
        gravity: Float,
        walls: List<Segment>,
        dt: Float,
        settings: BallSettings,
    ): StepResult {
        if (!(dt > 0f) || !acceleration.isFinite() || !gravity.isFinite()) return StepResult(ball, 0f)
        val expectedSpeed = ball.velocity.length + acceleration.length * dt
        val maxMove = settings.radius * settings.maxStepOfRadius
        val subSteps = ceil(expectedSpeed * dt / maxMove).toInt().coerceIn(1, MAX_SUB_STEPS)
        val h = dt / subSteps
        var b = ball
        var impact = 0f
        repeat(subSteps) {
            val r = subStep(b, acceleration, gravity, walls, h, settings)
            b = r.ball
            impact = max(impact, r.impactSpeed)
        }
        return StepResult(b, impact)
    }

    private fun subStep(
        ball: Ball,
        acceleration: Vec2,
        gravity: Float,
        walls: List<Segment>,
        h: Float,
        s: BallSettings,
    ): StepResult {
        val limit = s.rollingResistance * gravity
        // A sub-step moves less than a radius, so walls beyond two radii cannot be reached
        val near = nearby(walls, ball.position, 2f * s.radius + CONTACT_SLOP)
        val normals = contactNormals(ball.position, near, s.radius)
        val free = freeAcceleration(acceleration, normals)
        // Only a slow ball can rest; one that was resting needs a clearly harder push to start again
        val slow = ball.velocity.length < s.restSpeed
        val threshold = limit * if (ball.resting) s.wakeFactor else 1f
        if (slow && free.length <= threshold) {
            return StepResult(Ball(ball.position, Vec2.ZERO, resting = true), 0f)
        }

        // The walls it leans on take the push into them, so sliding along a wall is not a series of hits
        val pushed = ball.velocity + free * h
        val speed = pushed.length
        val slowed = if (speed > 0f) pushed * (max(0f, speed - limit * h) / speed) else pushed
        return collide(Ball(ball.position + slowed * h, slowed, resting = false), near, s)
    }

    private fun collide(ball: Ball, walls: List<Segment>, s: BallSettings): StepResult {
        var position = ball.position
        var velocity = ball.velocity
        var impact = 0f
        for (wall in walls) {
            val q = wall.closestPoint(position)
            val away = position - q
            val distance = away.length
            if (distance >= s.radius) continue
            val n = away.normalizedOr(-velocity.normalizedOr(Vec2(0f, -1f)))
            position = q + n * s.radius
            val into = velocity dot n
            if (into < 0f) {
                val bounces = -into >= s.bounceThreshold
                velocity -= n * ((1f + if (bounces) s.restitution else 0f) * into)
                if (bounces) impact = max(impact, -into)
            }
        }
        return StepResult(Ball(position, velocity, resting = false), impact)
    }

    /** The walls that come within reach of p (a cheap box test before the exact one). */
    private fun nearby(walls: List<Segment>, p: Vec2, reach: Float): List<Segment> = walls.filter { w ->
        p.x >= minOf(w.a.x, w.b.x) - reach && p.x <= maxOf(w.a.x, w.b.x) + reach &&
            p.y >= minOf(w.a.y, w.b.y) - reach && p.y <= maxOf(w.a.y, w.b.y) + reach
    }

    /** Directions out of the walls the ball touches. */
    private fun contactNormals(p: Vec2, walls: List<Segment>, radius: Float): List<Vec2> =
        walls.mapNotNull { wall ->
            val away = p - wall.closestPoint(p)
            if (away.length <= radius + CONTACT_SLOP) away.normalizedOr(Vec2.ZERO) else null
        }.filter { it != Vec2.ZERO }

    /** The push left once the walls the ball is pressed against take their part (twice, for a corner). */
    fun freeAcceleration(acceleration: Vec2, normals: List<Vec2>): Vec2 {
        var free = acceleration
        repeat(2) {
            for (n in normals) {
                val into = free dot n
                if (into < 0f) free -= n * into
            }
        }
        return free
    }
}

/** Turns the puck's tilt into the board's in-plane gravity. */
object BoardTilt {
    /**
     * @param gravityInBoard the world's gravity (m/s², about 9.81 long) in the puck's frame
     * @param gravityScale below 1 the ball rolls slower, like a toy in slow motion (TekkyuAR uses 0.3)
     * @param cellSizeMetres how large one cell of the maze is on the real puck
     * @return in-plane acceleration in cells/s²
     */
    fun inPlaneAcceleration(gravityInBoard: Vec3, gravityScale: Float, cellSizeMetres: Float): Vec2 {
        require(cellSizeMetres > 0f) { "cellSizeMetres must be positive, got $cellSizeMetres" }
        val k = gravityScale / cellSizeMetres
        return Vec2(gravityInBoard.x * k, gravityInBoard.y * k)
    }

    /** The board's full scaled gravity in cells/s², for the rolling resistance. */
    fun fullGravity(gravityScale: Float, cellSizeMetres: Float): Float {
        require(cellSizeMetres > 0f) { "cellSizeMetres must be positive, got $cellSizeMetres" }
        return STANDARD_GRAVITY * gravityScale / cellSizeMetres
    }

    const val STANDARD_GRAVITY = 9.81f
}
