package jp.smdlab.puckphone.demo.folio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * The folio demo's screens: light colours, as dark ones show through on AURA's see-through glasses,
 * and nothing at all (black, which shows as nothing) while the case is closed.
 */
private object Look {
    val paper = Color.rgb(252, 250, 245)
    val ink = Color.rgb(30, 32, 40)
    val sub = Color.rgb(120, 115, 105)
    val accent = Color.rgb(214, 96, 40)
    val accentSoft = Color.rgb(250, 230, 215)
    val button = Color.rgb(236, 232, 224)

    /** Wrapped text at (x, y), [width] wide; returns its height. */
    fun text(canvas: Canvas, text: String, paint: TextPaint, x: Float, y: Float, width: Float): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.15f)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    fun paint(color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        isFakeBoldText = bold
    }
}

/** A screen that redraws when the book changes, while it is shown. */
abstract class FolioScreen(context: Context, protected val book: FolioBook) : View(context) {
    private val listener: () -> Unit = { invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        book.addListener(listener)
    }

    override fun onDetachedFromWindow() {
        book.removeListener(listener)
        super.onDetachedFromWindow()
    }

    final override fun onDraw(canvas: Canvas) {
        if (book.posture == Posture.CLOSED) {
            canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            return
        }
        canvas.drawColor(Look.paper)
        draw(canvas, book.posture)
    }

    protected abstract fun draw(canvas: Canvas, posture: Posture)
}

/**
 * The cover's screen, left of the puck. Opened flat: the left page, the ingredients and every step
 * (the one on the puck marked). Standing: the step large, to read from a little way off.
 */
class FolioCoverView(context: Context, book: FolioBook) : FolioScreen(context, book) {

    private val title = Look.paint(Look.ink, bold = true)
    private val body = Look.paint(Look.ink)
    private val sub = Look.paint(Look.sub)
    private val accent = Look.paint(Look.accent, bold = true)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas, posture: Posture) =
        if (posture == Posture.STAND) drawStep(canvas) else drawPage(canvas)

    private fun drawPage(canvas: Canvas) {
        val pad = width * 0.07f
        val inner = width - 2 * pad
        val recipe = book.recipe
        var y = pad
        title.textSize = width * 0.09f
        y += Look.text(canvas, recipe.title, title, pad, y, inner)
        sub.textSize = width * 0.045f
        y += Look.text(canvas, "${recipe.serves}　約 ${recipe.steps.sumOf { it.minutes }} 分", sub, pad, y, inner) + pad * 0.6f

        accent.textSize = width * 0.05f
        y += Look.text(canvas, "材料", accent, pad, y, inner) + pad * 0.2f
        body.textSize = width * 0.045f
        y += Look.text(canvas, recipe.ingredients.joinToString("\n"), body, pad, y, inner) + pad * 0.6f

        y += Look.text(canvas, "手順", accent, pad, y, inner) + pad * 0.2f
        recipe.steps.forEachIndexed { i, step ->
            val line = "${i + 1}. ${step.title}（${step.minutes} 分）"
            val isCurrent = i == book.step
            val paint = if (isCurrent) accent else body
            if (isCurrent) {
                fill.color = Look.accentSoft
                val h = paint.textSize * 1.5f
                canvas.drawRoundRect(RectF(pad * 0.5f, y - h * 0.12f, width - pad * 0.5f, y + h * 0.88f), h * 0.2f, h * 0.2f, fill)
            }
            y += Look.text(canvas, line, paint, pad, y, inner) + pad * 0.15f
        }
    }

    private fun drawStep(canvas: Canvas) {
        val pad = width * 0.08f
        val inner = width - 2 * pad
        val step = book.current
        var y = pad
        sub.textSize = width * 0.06f
        y += Look.text(canvas, "${book.recipe.title}　${book.step + 1} / ${book.recipe.steps.size}", sub, pad, y, inner) + pad * 0.5f
        title.textSize = width * 0.11f
        y += Look.text(canvas, step.title, title, pad, y, inner) + pad * 0.5f
        body.textSize = width * 0.075f
        y += Look.text(canvas, step.text, body, pad, y, inner) + pad * 0.6f
        accent.textSize = width * 0.07f
        Look.text(canvas, "目安 ${step.minutes} 分", accent, pad, y, inner)
    }
}

/**
 * The puck's screen, the right page: the step to do now, with ◀ 前へ / 次へ ▶. Standing, it is the
 * keyboard's place: two large buttons. A tap on the left or right third, or a swipe, turns the step.
 */
class FolioPuckView(context: Context, book: FolioBook) : FolioScreen(context, book) {

    private val title = Look.paint(Look.ink, bold = true)
    private val body = Look.paint(Look.ink)
    private val sub = Look.paint(Look.sub)
    private val buttonText = Look.paint(Look.ink, bold = true).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var downX = 0f
    private var downY = 0f

    override fun draw(canvas: Canvas, posture: Posture) {
        if (posture == Posture.STAND) drawButtons(canvas) else drawStep(canvas)
    }

    private fun drawStep(canvas: Canvas) {
        val pad = width * PuckLayout.PAD
        val inner = width - 2 * pad
        val step = book.current
        var y = pad
        sub.textSize = width * 0.05f
        y += Look.text(canvas, "手順 ${book.step + 1} / ${book.recipe.steps.size}　目安 ${step.minutes} 分", sub, pad, y, inner) + pad * 0.4f
        title.textSize = width * 0.09f
        y += Look.text(canvas, step.title, title, pad, y, inner) + pad * 0.4f
        body.textSize = width * 0.06f
        Look.text(canvas, step.text, body, pad, y, inner)
        val barTop = PuckLayout.barTop(width.toFloat(), height.toFloat())
        drawButton(canvas, RectF(pad, barTop, width / 2f - pad / 2, height - pad), "◀ 前へ", !book.isFirst)
        drawButton(canvas, RectF(width / 2f + pad / 2, barTop, width - pad, height - pad), "次へ ▶", !book.isLast)
    }

    private fun drawButtons(canvas: Canvas) {
        val pad = width * PuckLayout.PAD
        sub.textSize = width * 0.05f
        Look.text(canvas, "手順 ${book.step + 1} / ${book.recipe.steps.size}（フタに大きく表示中）", sub, pad, pad, width - 2 * pad)
        val top = PuckLayout.buttonsTop(width.toFloat())
        val mid = PuckLayout.buttonsMiddle(width.toFloat(), height.toFloat())
        drawButton(canvas, RectF(pad, top, width - pad, mid - pad / 2), "◀ 前へ", !book.isFirst)
        drawButton(canvas, RectF(pad, mid + pad / 2, width - pad, height - pad), "次へ ▶", !book.isLast)
    }

    private fun drawButton(canvas: Canvas, box: RectF, label: String, isEnabled: Boolean) {
        fill.color = if (isEnabled) Look.button else Look.paper
        canvas.drawRoundRect(box, box.height() * 0.2f, box.height() * 0.2f, fill)
        buttonText.color = if (isEnabled) Look.ink else Look.sub
        buttonText.textSize = (box.height() * 0.3f).coerceAtMost(width * 0.09f)
        canvas.drawText(label, box.centerX(), box.centerY() + buttonText.textSize * 0.35f, buttonText)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> book.move(Turn.of(downX, downY, event.x, event.y, width.toFloat(), height.toFloat(), book.posture))
        }
        return true
    }
}

/** Where the puck screen's buttons are, shared by the drawing and [Turn], in px of a w x h screen. */
object PuckLayout {
    const val PAD = 0.07f
    /** Opened: the row of ◀ 前へ / 次へ ▶ along the bottom, this much of the width tall. */
    private const val BAR = 0.3f
    /** Half open: the caption above the two large buttons. */
    private const val CAPTION = 0.2f

    fun barTop(w: Float, h: Float) = h - w * BAR
    fun buttonsTop(w: Float) = w * (PAD + CAPTION)
    fun buttonsMiddle(w: Float, h: Float): Float {
        val top = buttonsTop(w)
        return top + (h - w * PAD - top) / 2
    }
}

/** Which way a touch on the puck turns the step: -1 back, +1 on, 0 none. */
object Turn {
    fun of(downX: Float, downY: Float, upX: Float, upY: Float, width: Float, height: Float, posture: Posture): Int {
        if (posture == Posture.CLOSED || width <= 0f || height <= 0f) return 0
        val dx = upX - downX
        val dy = upY - downY
        // A slide to the right is on, to the left back: what felt right on AURA (device test 2026-12-20)
        if (abs(dx) > SWIPE * width && abs(dx) > abs(dy)) return if (dx > 0) 1 else -1
        if (abs(dx) > TAP * width || abs(dy) > TAP * width) return 0
        return if (posture == Posture.STAND) {
            // Two buttons, one above the other, under the caption
            when {
                upY < PuckLayout.buttonsTop(width) -> 0
                upY < PuckLayout.buttonsMiddle(width, height) -> -1
                else -> 1
            }
        } else {
            // The row along the bottom: back on the left half, on the right half
            when {
                upY < PuckLayout.barTop(width, height) -> 0
                upX < width / 2 -> -1
                else -> 1
            }
        }
    }

    /** A slide this far (of the width) is a swipe; a touch that moves less is a tap. */
    private const val SWIPE = 0.18f
    private const val TAP = 0.06f
}
