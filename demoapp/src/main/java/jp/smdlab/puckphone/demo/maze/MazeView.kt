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
 * D「パック迷路」: tilt the puck to roll the steel ball to the goal. A finger on the trackpad draws
 * a short-lived wall to stop the ball. Tap after the goal for the next maze.
 */
class MazeView(context: Context) : View(context), GravityListener, Choreographer.FrameCallback {

    private var game = newGame()
    private var gravity = FLAT
    private var lastFrameNanos = 0L
    private var lastStrokePoint: Vec2? = null
    /** The one finger that draws; a second finger is ignored. */
    private var strokePointer = MotionEvent.INVALID_POINTER_ID
    private var lastGravityNanos = 0L
    private var impactFlash = 0f

    // Layout: the board is fitted under a header, in pixels
    private val board = RectF()
    private var cellPx = 1f

    private val wallPaint = paint(Color.rgb(40, 52, 70)).apply { strokeCap = Paint.Cap.ROUND }
    private val drawnPaint = paint(Color.rgb(255, 140, 0)).apply { strokeCap = Paint.Cap.ROUND }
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

    /** The world's gravity in the puck's frame: x right, y down the screen, z out of it. */
    override fun onGravity(gravity: Vec3) {
        this.gravity = gravity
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
            impactFlash = if (game.lastImpactSpeed > IMPACT_FLASH_SPEED) 1f else (impactFlash - dt * 4f).coerceAtLeast(0f)
        }
        lastFrameNanos = frameTimeNanos
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val header = h * HEADER_FRACTION
        val margin = w * 0.04f
        cellPx = min((w - 2 * margin) / game.maze.width, (h - header - margin) / game.maze.height)
        val bw = cellPx * game.maze.width
        val bh = cellPx * game.maze.height
        board.set((w - bw) / 2, header, (w + bw) / 2, header + bh)
        wallPaint.strokeWidth = cellPx * 0.12f
        drawnPaint.strokeWidth = cellPx * 0.14f
        textPaint.textSize = header * 0.42f
    }

    override fun onDraw(canvas: Canvas) {
        drawHeader(canvas)
        canvas.drawRect(board, floorPaint)
        fillCell(canvas, game.maze.start, startPaint)
        fillCell(canvas, game.maze.goal, goalPaint)
        for (s in game.maze.wallSegments) line(canvas, s, wallPaint)
        for (w in game.drawnWalls) {
            drawnPaint.alpha = (255 * (w.secondsLeft / MazeGame.DRAWN_WALL_SECONDS).coerceIn(0.2f, 1f)).toInt()
            line(canvas, w.segment, drawnPaint)
        }
        val r = game.settings.ball.radius * cellPx
        val (bx, by) = toPx(game.ball.position)
        canvas.drawCircle(bx, by, r, ballPaint)
        canvas.drawCircle(bx - r * 0.35f, by - r * 0.35f, r * 0.3f, shinePaint)
        if (game.finished) drawGoal(canvas)
    }

    private fun drawHeader(canvas: Canvas) {
        val header = board.top
        val seconds = game.elapsedSeconds
        textPaint.color = if (impactFlash > 0f) Color.rgb(230, 60, 40) else Color.rgb(30, 40, 55)
        canvas.drawText("%.1f s".format(seconds), width / 2f, header * 0.62f, textPaint)
        // The tilt as a dot in a ring, so the tilt reading can be checked at a glance
        val cx = width * 0.88f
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
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (game.finished) {
                    game = newGame() // same size, so the layout stays
                    endStroke()
                } else {
                    strokePointer = event.getPointerId(0)
                    lastStrokePoint = toCells(event.x, event.y)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(strokePointer)
                val last = lastStrokePoint
                if (i < 0 || last == null) return true
                val p = toCells(event.getX(i), event.getY(i))
                if ((p - last).length >= STROKE_STEP_CELLS) {
                    game = game.drawStroke(listOf(last, p))
                    lastStrokePoint = p
                }
            }
            MotionEvent.ACTION_POINTER_UP ->
                if (event.getPointerId(event.actionIndex) == strokePointer) endStroke()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endStroke()
        }
        return true
    }

    private fun endStroke() {
        lastStrokePoint = null
        strokePointer = MotionEvent.INVALID_POINTER_ID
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

    private fun toCells(x: Float, y: Float) = Vec2((x - board.left) / cellPx, (y - board.top) / cellPx)

    private companion object {
        /** About 12 mm cells on the puck's 58 × 131 mm trackpad, under a header. */
        const val MAZE_WIDTH = 6
        const val MAZE_HEIGHT = 12
        const val HEADER_FRACTION = 0.1f
        const val STROKE_STEP_CELLS = 0.3f
        const val IMPACT_FLASH_SPEED = 2f
        const val STALE_GRAVITY_NANOS = 500_000_000L
        val FLAT = Vec3(0f, 0f, -BoardTilt.STANDARD_GRAVITY)

        fun newGame() = MazeGame.start(Maze.generate(MAZE_WIDTH, MAZE_HEIGHT, Random.nextInt()))

        fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    }
}
