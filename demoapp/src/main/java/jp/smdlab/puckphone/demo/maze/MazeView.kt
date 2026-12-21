package jp.smdlab.puckphone.demo.maze

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import jp.smdlab.puckphone.demo.GravityListener
import kotlin.math.min
import kotlin.random.Random

/**
 * D「パック迷路」: tilt the puck to roll the steel ball to the goal. The puck is held sideways in the left hand
 * (turned a quarter clockwise from upright, the film's targets 1 and 2 at its right end), so the game is drawn
 * turned: a wide board on the left, and two buttons over those targets for the right forefinger (found by feel):
 * the upper one (on 1) makes the ball hop, the lower one (on 2) brakes it. Tap after the goal for the next maze.
 *
 * "Sideways" coordinates (X right, Y down as the puck is held) come from the screen's (x, y) as X = h - y, Y = x.
 */
class MazeView(context: Context) : View(context), GravityListener, Choreographer.FrameCallback {

    /**
     * The host, while the screen is on the puck: the walls and the ball are then stood on the screen in 3D, and
     * drawn here only as their footprints and the ball's shadow.
     */
    var host: jp.smdlab.puckphone.demo.PuckHost? = null
        set(value) {
            field = value
            wallsShownFor = null
            ballShown = false
        }
    /** Whether the host stands the walls and ball in 3D (not in the app's own preview). */
    private val in3d: Boolean
        get() = host?.drawsPuckModels == true
    private var ballShown = false
    /** The maze whose walls the host shows (null: none yet), and where the ball was sent, screen px. */
    private var wallsShownFor: Maze? = null
    private var ballSentAt: Vec3? = null

    private var game = newGame()
    private var gravity = FLAT
    private var lastFrameNanos = 0L
    /** The hop and brake buttons' centres and radius, px. */
    private var hopAt = Vec2.ZERO
    private var brakeAt = Vec2.ZERO
    private var buttonRadius = 1f
    /** How long each button still shows pressed, s. */
    private var hopLit = 0f
    private var brakeLit = 0f
    /** The screen held sideways: its width and height then. */
    private var sideW = 1f
    private var sideH = 1f
    /** Draws in sideways coordinates onto the upright screen. */
    private val sideways = android.graphics.Matrix()
    private var lastGravityNanos = 0L
    private var impactFlash = 0f

    // Layout: the board is fitted under a header, in pixels
    private val board = RectF()
    private var cellPx = 1f

    private val wallPaint = paint(Color.rgb(40, 52, 70)).apply { strokeCap = Paint.Cap.ROUND }
    private val hopPaint = paint(Color.rgb(255, 140, 0))
    private val brakePaint = paint(Color.rgb(230, 60, 60))
    private val litPaint = paint(Color.rgb(255, 230, 120))
    private val shadowPaint = paint(Color.argb(70, 20, 30, 40))
    private val buttonTextPaint = paint(Color.WHITE).apply { textAlign = Paint.Align.CENTER }
    private val floorPaint = paint(Color.rgb(236, 240, 245))
    private val goalPaint = paint(Color.rgb(120, 220, 140))
    private val startPaint = paint(Color.rgb(200, 220, 255))
    private val ballPaint = paint(Color.rgb(120, 128, 140))
    private val shinePaint = paint(Color.argb(200, 255, 255, 255))
    private val textPaint = paint(Color.rgb(30, 40, 55)).apply { textAlign = Paint.Align.CENTER }
    private val tiltPaint = paint(Color.rgb(0, 120, 255))

    init {
        setBackgroundColor(Color.WHITE)
    }

    /** The world's gravity in the puck's frame (x right, y down the screen, z out of it), kept in the board's sideways frame. */
    override fun onGravity(gravity: Vec3) {
        // Into the board's sideways frame: its right is the screen's up, its down the screen's right
        this.gravity = Vec3(-gravity.y, gravity.x, gravity.z)
        lastGravityNanos = System.nanoTime()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (lastFrameNanos != 0L) {
            val dt = (frameTimeNanos - lastFrameNanos) / 1e9f
            // When the tilt stops coming (tracking lost, host paused), the board is taken as level
            if (System.nanoTime() - lastGravityNanos > STALE_GRAVITY_NANOS) gravity = FLAT
            game = game.step(dt, gravity)
            hopLit = (hopLit - dt).coerceAtLeast(0f)
            brakeLit = (brakeLit - dt).coerceAtLeast(0f)
            impactFlash = if (game.lastImpactSpeed > IMPACT_FLASH_SPEED) 1f else (impactFlash - dt * 4f).coerceAtLeast(0f)
            show3d()
        }
        lastFrameNanos = frameTimeNanos
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    /** Sends the host the walls (once a maze) and the ball's place (when it moves). */
    private fun show3d() {
        val h = host?.takeIf { in3d } ?: return
        if (cellPx <= MIN_CELL_PX) return
        if (wallsShownFor !== game.maze) {
            h.putModel(WALLS, Maze3d.walls(game.maze.wallSegments, ::toScreen, cellPx, width, height), width / 2f, height / 2f, 0f)
            wallsShownFor = game.maze
        }
        // The ball once (it keeps its size from maze to maze), then only its moves
        if (!ballShown) {
            val p = toScreen(game.ball.position)
            h.putModel(BALL, Maze3d.ball(game.settings.ball.radius * cellPx), p.x, p.y, game.settings.ball.radius * cellPx)
            ballShown = true
            ballSentAt = null
        }
        val p = toScreen(game.ball.position)
        val at = Vec3(p.x, p.y, (game.settings.ball.radius + game.height) * cellPx)
        val last = ballSentAt
        if (last == null || kotlin.math.abs(at.x - last.x) + kotlin.math.abs(at.y - last.y) + kotlin.math.abs(at.z - last.z) > MOVE_STEP_PX) {
            h.moveModel(BALL, at.x, at.y, at.z)
            ballSentAt = at
        }
    }

    /** A point in cells to the upright screen's pixels: sideways (X, Y) is screen (Y, h - X). */
    private fun toScreen(p: Vec2): Vec2 {
        val (x, y) = toPx(p)
        return Vec2(y, height - x)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        wallsShownFor = null
        sideW = h.toFloat()
        sideH = w.toFloat()
        // Screen x = Y, y = h - X
        sideways.setValues(floatArrayOf(0f, 1f, 0f, -1f, 0f, h.toFloat(), 0f, 0f, 1f))
        val header = sideH * HEADER_FRACTION
        val margin = sideH * 0.03f
        // The screen is the puck's face, so its width is the face's: targets 1 and 2 lie at the right end, one above
        // the other, and the board takes the rest
        val pxPerMm = w / FACE_WIDTH_MM
        val buttonsX = sideW / 2f + TARGET_ALONG_MM * pxPerMm
        buttonRadius = BUTTON_RADIUS_MM * pxPerMm
        hopAt = Vec2(buttonsX, sideH / 2f - TARGET_SIDE_MM * pxPerMm)
        brakeAt = Vec2(buttonsX, sideH / 2f + TARGET_SIDE_MM * pxPerMm)
        val boardRight = buttonsX - buttonRadius - margin
        // On a screen of another shape (the phone preview) the board still gets some room
        cellPx = min((boardRight - margin) / game.maze.width, (sideH - header - margin) / game.maze.height).coerceAtLeast(MIN_CELL_PX)
        val bw = cellPx * game.maze.width
        val bh = cellPx * game.maze.height
        val left = (margin + boardRight - bw) / 2
        board.set(left, header, left + bw, header + bh)
        wallPaint.strokeWidth = cellPx * 0.12f
        textPaint.textSize = header * 0.42f
        buttonTextPaint.textSize = buttonRadius * 0.5f
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.concat(sideways)
        drawSideways(canvas)
        canvas.restore()
    }

    private fun drawSideways(canvas: Canvas) {
        drawHeader(canvas)
        canvas.drawRect(board, floorPaint)
        fillCell(canvas, game.maze.start, startPaint)
        fillCell(canvas, game.maze.goal, goalPaint)
        for (s in game.maze.wallSegments) line(canvas, s, wallPaint)
        val r = game.settings.ball.radius * cellPx
        val (bx, by) = toPx(game.ball.position)
        // In the air the ball's shadow stays on the board and the ball, nearer the eye, looks larger
        val lift = game.height * cellPx
        if (in3d) {
            // The ball stands above the screen in 3D: here only its shadow
            canvas.drawCircle(bx, by, r, shadowPaint)
        } else {
            if (lift > 0f) canvas.drawCircle(bx + lift * 0.4f, by + lift * 0.4f, r, shadowPaint)
            val shown = r * (1f + game.height * 0.5f)
            canvas.drawCircle(bx, by, shown, ballPaint)
            canvas.drawCircle(bx - shown * 0.35f, by - shown * 0.35f, shown * 0.3f, shinePaint)
        }
        drawButton(canvas, hopAt, hopPaint, "ジャンプ", hopLit > 0f)
        drawButton(canvas, brakeAt, brakePaint, "ブレーキ", brakeLit > 0f)
        if (game.finished) drawGoal(canvas)
    }

    private fun drawButton(canvas: Canvas, at: Vec2, paint: Paint, label: String, lit: Boolean) {
        // Pressed, the button grows inside a yellow ring, so the press is seen to arrive
        val r = if (lit) buttonRadius * 1.1f else buttonRadius
        if (lit) canvas.drawCircle(at.x, at.y, r * 1.12f, litPaint)
        canvas.drawCircle(at.x, at.y, r, paint)
        canvas.drawText(label, at.x, at.y + buttonTextPaint.textSize * 0.35f, buttonTextPaint)
    }

    private fun drawHeader(canvas: Canvas) {
        val header = board.top
        val seconds = game.elapsedSeconds
        textPaint.color = if (impactFlash > 0f) Color.rgb(230, 60, 40) else Color.rgb(30, 40, 55)
        canvas.drawText("%.1f s".format(seconds), sideW / 2f, header * 0.62f, textPaint)
        // The tilt as a dot in a ring, so the tilt reading can be checked at a glance
        val cx = board.right - header * 0.5f // left of the buttons, which take the right end
        val cy = header * 0.5f
        val ring = header * 0.3f
        tiltPaint.style = Paint.Style.STROKE
        tiltPaint.strokeWidth = 2f
        canvas.drawCircle(cx, cy, ring, tiltPaint)
        tiltPaint.style = Paint.Style.FILL
        val g = BoardTilt.STANDARD_GRAVITY
        canvas.drawCircle(cx + gravity.x / g * ring, cy + gravity.y / g * ring, ring * 0.25f, tiltPaint)
    }

    private fun drawGoal(canvas: Canvas) {
        val y = board.centerY()
        canvas.drawRect(board.left, y - textPaint.textSize * 1.6f, board.right, y + textPaint.textSize, shinePaint)
        textPaint.color = Color.rgb(20, 130, 60)
        canvas.drawText("GOAL!", board.centerX(), y - textPaint.textSize * 0.4f, textPaint)
        textPaint.color = Color.rgb(30, 40, 55)
        canvas.drawText("タップで次の迷路", board.centerX(), y + textPaint.textSize * 0.6f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // A finger of the holding hand may rest on the screen while the forefinger presses
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN) return true
        val i = event.actionIndex
        val at = Vec2(height - event.getY(i), event.getX(i)) // sideways
        game = when {
            game.finished -> newGame() // same size, so the layout stays
            (at - hopAt).length <= buttonRadius * TOUCH_SLACK -> game.hop().also { hopLit = LIT_SECONDS }
            (at - brakeAt).length <= buttonRadius * TOUCH_SLACK -> game.brake().also { brakeLit = LIT_SECONDS }
            else -> game
        }
        return true
    }

    private fun fillCell(canvas: Canvas, c: Cell, paint: Paint) {
        val l = board.left + c.x * cellPx
        val t = board.top + c.y * cellPx
        canvas.drawRect(l, t, l + cellPx, t + cellPx, paint)
    }

    private fun line(canvas: Canvas, s: Segment, paint: Paint) {
        val (ax, ay) = toPx(s.a)
        val (bx, by) = toPx(s.b)
        canvas.drawLine(ax, ay, bx, by, paint)
    }

    private fun toPx(p: Vec2) = Pair(board.left + p.x * cellPx, board.top + p.y * cellPx)

    private companion object {
        /** A wide maze for the puck held sideways: about 9.6 mm cells left of the buttons. */
        const val MAZE_WIDTH = 11
        const val MAZE_HEIGHT = 5
        const val HEADER_FRACTION = 0.1f
        /**
         * The puck's face, and where the film's targets 1 and 2 are on it held sideways: 52.5 mm right of the
         * centre, 17.5 mm above and below it.
         */
        const val FACE_WIDTH_MM = 58f
        const val TARGET_ALONG_MM = 52.5f
        const val TARGET_SIDE_MM = 17.5f
        const val BUTTON_RADIUS_MM = 9f
        /** A touch this far out of a button (as a part of its radius) still presses it: the tracking is a few mm off. */
        const val TOUCH_SLACK = 1.3f
        const val IMPACT_FLASH_SPEED = 2f
        const val STALE_GRAVITY_NANOS = 500_000_000L
        val FLAT = Vec3(0f, 0f, -BoardTilt.STANDARD_GRAVITY)

        fun newGame() = MazeGame.start(Maze.generate(MAZE_WIDTH, MAZE_HEIGHT, Random.nextInt()), MazeSettings(cellSizeMetres = CELL_M))

        /** About the cells' size on the face. */
        const val CELL_M = 0.0096f
        const val MIN_CELL_PX = 8f
        const val LIT_SECONDS = 0.3f
        const val WALLS = "maze-walls"
        const val BALL = "maze-ball"
        /** The ball is sent again once it has moved this far, px (all three axes together). */
        const val MOVE_STEP_PX = 0.5f

        fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    }
}
