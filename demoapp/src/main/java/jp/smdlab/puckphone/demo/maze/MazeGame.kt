package jp.smdlab.puckphone.demo.maze

/** The centre of a cell, in cells. */
fun Cell.center() = Vec2(x + 0.5f, y + 0.5f)

/** How the game feels on the real puck. */
data class MazeSettings(
    /** One cell on the puck's screen (the view sets it from its board: about 7.6 mm). */
    val cellSizeMetres: Float = 0.012f,
    /** Below 1 the ball rolls slower than a real one (TekkyuAR uses 0.3). */
    val gravityScale: Float = 0.3f,
    val ball: BallSettings = BallSettings(),
)

/**
 * "パック迷路": tilt the puck and the steel ball rolls through the maze shown on it. Immutable: every call returns
 * the next state.
 */
data class MazeGame(
    val maze: Maze,
    val ball: Ball,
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
        val result = BallPhysics.step(ball, accel, gravity, maze.wallSegments, step, settings.ball)
        return copy(
            ball = result.ball,
            elapsedSeconds = elapsedSeconds + step,
            finished = isInGoal(result.ball.position),
            lastImpactSpeed = result.impactSpeed,
        )
    }

    fun withBall(newBall: Ball) = copy(ball = newBall)

    fun restart() = start(maze, settings)

    /** More than half of the ball inside the goal cell (the centre is in the cell). */
    private fun isInGoal(p: Vec2): Boolean {
        val g = maze.goal
        return p.x >= g.x && p.x < g.x + 1 && p.y >= g.y && p.y < g.y + 1
    }

    companion object {
        /** The longest step the game takes at once, s. */
        const val MAX_STEP_SECONDS = 1f / 30f

        fun start(maze: Maze, settings: MazeSettings = MazeSettings()) = MazeGame(
            maze = maze,
            ball = Ball(maze.start.center()),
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
