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
 * "パック迷路": tilt the puck and the steel ball rolls through the maze shown on it. Two buttons help: [hop] makes
 * the ball jump a little (in the air the tilt and the rolling resistance do not act on it, so it sails on), and
 * [brake] takes most of its speed. Immutable: every call returns the next state.
 */
data class MazeGame(
    val maze: Maze,
    val ball: Ball,
    /** How high the ball is over the board, cells (0: rolling on it). */
    val height: Float,
    /** How fast it rises (negative: falls), cells/s. */
    val climb: Float,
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
        val inAir = height > 0f || climb > 0f
        // In the air the board neither pushes nor holds the ball; the walls still stop it
        val result = if (inAir) {
            BallPhysics.step(ball.copy(resting = false), Vec2.ZERO, 0f, maze.wallSegments, step, settings.ball)
        } else {
            BallPhysics.step(ball, accel, gravity, maze.wallSegments, step, settings.ball)
        }
        val newClimb = if (inAir) climb - HOP_GRAVITY * step else 0f
        val newHeight = if (inAir) maxOf(0f, height + (climb + newClimb) / 2f * step) else 0f
        return copy(
            ball = result.ball,
            height = newHeight,
            climb = if (newHeight > 0f) newClimb else 0f,
            elapsedSeconds = elapsedSeconds + step,
            finished = isInGoal(result.ball.position),
            lastImpactSpeed = result.impactSpeed,
        )
    }

    /** The ball jumps [HOP_HEIGHT_CELLS] high; not again while it is in the air. */
    fun hop(): MazeGame {
        if (finished || height > 0f || climb > 0f) return this
        return copy(climb = kotlin.math.sqrt(2f * HOP_GRAVITY * HOP_HEIGHT_CELLS))
    }

    /** The ball loses most of its speed at once. */
    fun brake(): MazeGame = if (finished) this else copy(ball = ball.copy(velocity = ball.velocity * BRAKE_KEEPS))

    fun withBall(newBall: Ball) = copy(ball = newBall)

    fun restart() = start(maze, settings)

    /** More than half of the ball inside the goal cell (the centre is in the cell). */
    private fun isInGoal(p: Vec2): Boolean {
        val g = maze.goal
        return p.x >= g.x && p.x < g.x + 1 && p.y >= g.y && p.y < g.y + 1
    }

    companion object {
        /** A hop rises this high (cells): about the ball's size, less than the walls. */
        const val HOP_HEIGHT_CELLS = 0.6f
        /** And stays up this long (s): the board's own gravity would bring it down in a tenth of a second. */
        const val HOP_SECONDS = 0.5f
        /** The pull that brings a hop down in [HOP_SECONDS], cells/s². */
        const val HOP_GRAVITY = 8f * HOP_HEIGHT_CELLS / (HOP_SECONDS * HOP_SECONDS)
        /** A brake leaves this part of the speed. */
        const val BRAKE_KEEPS = 0.15f
        /** The longest step the game takes at once, s. */
        const val MAX_STEP_SECONDS = 1f / 30f

        fun start(maze: Maze, settings: MazeSettings = MazeSettings()) = MazeGame(
            maze = maze,
            ball = Ball(maze.start.center()),
            height = 0f,
            climb = 0f,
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
