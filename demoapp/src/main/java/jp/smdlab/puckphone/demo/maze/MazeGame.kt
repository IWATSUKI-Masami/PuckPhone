package jp.smdlab.puckphone.demo.maze

/** The centre of a cell, in cells. */
fun Cell.center() = Vec2(x + 0.5f, y + 0.5f)

/** A wall the player drew with a finger; it fades after [MazeGame.DRAWN_WALL_SECONDS]. */
data class DrawnWall(val segment: Segment, val secondsLeft: Float)

/** How the game feels on the real puck. */
data class MazeSettings(
    /** One cell on the puck's screen; the trackpad is about 58 × 131 mm. */
    val cellSizeMetres: Float = 0.012f,
    /** Below 1 the ball rolls slower than a real one (TekkyuAR uses 0.3). */
    val gravityScale: Float = 0.3f,
    val ball: BallSettings = BallSettings(),
)

/**
 * "パック迷路": tilt the puck and the steel ball rolls through the maze shown on it; a finger
 * stroke draws a short-lived wall. Immutable: every call returns the next state.
 */
data class MazeGame(
    val maze: Maze,
    val ball: Ball,
    val drawnWalls: List<DrawnWall>,
    val elapsedSeconds: Float,
    val finished: Boolean,
    val lastImpactSpeed: Float,
    val settings: MazeSettings,
) {
    /**
     * Advances the game.
     * @param gravityInBoard the world's gravity in the puck's frame (x right, y down the screen, z out of it), m/s²
     */
    fun step(dt: Float, gravityInBoard: Vec3): MazeGame {
        val finiteTilt = gravityInBoard.x.isFinite() && gravityInBoard.y.isFinite() && gravityInBoard.z.isFinite()
        if (finished || !(dt > 0f) || !finiteTilt) return this
        // After a pause (app resumed, a long GC) the step is shortened, so the ball cannot fly through walls
        val step = minOf(dt, MAX_STEP_SECONDS)
        val accel = BoardTilt.inPlaneAcceleration(gravityInBoard, settings.gravityScale, settings.cellSizeMetres)
        val gravity = BoardTilt.fullGravity(settings.gravityScale, settings.cellSizeMetres)
        val walls = maze.wallSegments + drawnWalls.map { it.segment }
        val result = BallPhysics.step(ball, accel, gravity, walls, step, settings.ball)
        return copy(
            ball = result.ball,
            drawnWalls = drawnWalls.map { it.copy(secondsLeft = it.secondsLeft - step) }.filter { it.secondsLeft > 0f },
            elapsedSeconds = elapsedSeconds + step,
            finished = isInGoal(result.ball.position),
            lastImpactSpeed = result.impactSpeed,
        )
    }

    /** Adds a finger stroke (points in cells) as walls, leaving out any piece that would touch the ball. */
    fun drawStroke(points: List<Vec2>): MazeGame {
        val clearance = settings.ball.radius * 1.2f
        val added = points.zipWithNext { a, b -> Segment(a, b) }
            .filter { (ball.position - it.closestPoint(ball.position)).length > clearance }
            .map { DrawnWall(it, DRAWN_WALL_SECONDS) }
        return copy(drawnWalls = drawnWalls + added)
    }

    fun withBall(newBall: Ball) = copy(ball = newBall)

    fun restart() = start(maze, settings)

    /** More than half of the ball inside the goal cell (the centre is in the cell). */
    private fun isInGoal(p: Vec2): Boolean {
        val g = maze.goal
        return p.x >= g.x && p.x < g.x + 1 && p.y >= g.y && p.y < g.y + 1
    }

    companion object {
        const val DRAWN_WALL_SECONDS = 3f
        /** The longest step the game takes at once, s. */
        const val MAX_STEP_SECONDS = 1f / 30f

        fun start(maze: Maze, settings: MazeSettings = MazeSettings()) = MazeGame(
            maze = maze,
            ball = Ball(maze.start.center()),
            drawnWalls = emptyList(),
            elapsedSeconds = 0f,
            finished = false,
            lastImpactSpeed = 0f,
            settings = settings,
        )
    }
}

internal fun Wall.toSegment(): Segment =
    if (isVertical) Segment(Vec2(x.toFloat(), y.toFloat()), Vec2(x.toFloat(), y + 1f))
    else Segment(Vec2(x.toFloat(), y.toFloat()), Vec2(x + 1f, y.toFloat()))
