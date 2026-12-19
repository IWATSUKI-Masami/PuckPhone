package jp.smdlab.puckphone.demo.album

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View

/**
 * The album on the puck: a grid of tiles; tap one to open it; flick it up to send it into space,
 * down to bring it back; tap again for the grid.
 */
class AlbumView(context: Context, private val app: AlbumApp) : View(context) {

    private var tracker = GestureTracker()
    private var finger = MotionEvent.INVALID_POINTER_ID
    private var lastY = 0f
    private var scrollPx = 0f

    private val ink = Color.rgb(25, 30, 40)
    private val sub = Color.rgb(100, 110, 125)
    private val accent = Color.rgb(0, 120, 255)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val center = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        setBackgroundColor(Color.rgb(248, 249, 251))
    }

    private val grid get() = AlbumGrid(width.toFloat(), COLUMNS, topPx = height * HEADER_FRACTION)

    override fun onDraw(canvas: Canvas) {
        val item = app.state.focusedItem
        if (item == null) drawGrid(canvas) else drawFocused(canvas, item)
    }

    private fun drawGrid(canvas: Canvas) {
        val g = grid
        val items = app.state.items
        canvas.save()
        canvas.clipRect(0f, g.topPx, width.toFloat(), height.toFloat())
        items.forEachIndexed { i, item ->
            val row = i / COLUMNS
            val col = i % COLUMNS
            val top = g.topPx + row * g.cellPx - scrollPx
            if (top > height || top + g.cellPx < g.topPx) return@forEachIndexed
            val r = RectF(col * g.cellPx + GAP, top + GAP, (col + 1) * g.cellPx - GAP, top + g.cellPx - GAP)
            drawTile(canvas, item, r)
        }
        canvas.restore()
        text.color = ink
        text.textSize = width * 0.07f
        canvas.drawText("アルバム", width * 0.05f, g.topPx * 0.55f, text)
        text.color = sub
        text.textSize = width * 0.04f
        val note = if (app.hasPhotoPermission) "タップで開く" else "写真の許可なし（3D のみ）"
        canvas.drawText(note, width * 0.05f, g.topPx * 0.88f, text)
    }

    private fun drawTile(canvas: Canvas, item: AlbumItem, r: RectF) {
        when (item) {
            is AlbumItem.Photo -> {
                val bmp = app.image(item, THUMB_PX) { invalidate() }
                if (bmp == null) {
                    fill.color = Color.rgb(225, 229, 235)
                    canvas.drawRect(r, fill)
                } else {
                    drawCropped(canvas, bmp, r)
                }
            }
            is AlbumItem.Model -> {
                fill.color = Color.rgb(255, 214, 120)
                canvas.drawRoundRect(r, 16f, 16f, fill)
                center.color = ink
                center.textSize = r.width() * 0.3f
                canvas.drawText("3D", r.centerX(), r.centerY(), center)
                center.textSize = r.width() * 0.13f
                canvas.drawText(item.title, r.centerX(), r.bottom - r.height() * 0.12f, center)
            }
        }
    }

    private fun drawFocused(canvas: Canvas, item: AlbumItem) {
        val area = RectF(0f, 0f, width.toFloat(), height * 0.8f)
        when (item) {
            is AlbumItem.Photo -> {
                val bmp = app.image(item, LARGE_PX) { invalidate() }
                if (bmp != null) drawFitted(canvas, bmp, area)
            }
            is AlbumItem.Model -> {
                fill.color = Color.rgb(255, 244, 214)
                canvas.drawRect(area, fill)
                val message = if (app.state.isOut) "${item.title}\n空間に実物大で出ています" else "${item.title}\nパックの画面の上に立っています。\nパックを回すと横や裏が見えます"
                drawParagraph(canvas, message, area)
            }
        }
        if (app.state.isOut && item is AlbumItem.Photo) {
            fill.color = Color.argb(170, 255, 255, 255)
            canvas.drawRect(area, fill)
            drawParagraph(canvas, "空間に出ています", area)
        }
        // How to use it, under the picture
        center.color = accent
        center.textSize = width * 0.055f
        val hint = if (app.state.isOut) "↓ はじいて戻す" else "↑ はじいて空間へ"
        canvas.drawText(hint, width / 2f, height * 0.88f, center)
        center.color = sub
        center.textSize = width * 0.04f
        canvas.drawText("タップで一覧へ", width / 2f, height * 0.95f, center)
    }

    private fun drawParagraph(canvas: Canvas, message: String, area: RectF) {
        text.color = ink
        text.textSize = width * 0.06f
        val layout = StaticLayout.Builder.obtain(message, 0, message.length, text, (area.width() * 0.84f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        canvas.save()
        canvas.translate(area.left + area.width() * 0.08f, area.centerY() - layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    /** Fills r with the middle of the bitmap (a tile). */
    private fun drawCropped(canvas: Canvas, bmp: Bitmap, r: RectF) {
        val scale = maxOf(r.width() / bmp.width, r.height() / bmp.height)
        drawScaled(canvas, bmp, r, scale)
    }

    /** The whole bitmap inside r (the opened photo). */
    private fun drawFitted(canvas: Canvas, bmp: Bitmap, r: RectF) {
        val scale = minOf(r.width() / bmp.width, r.height() / bmp.height)
        drawScaled(canvas, bmp, r, scale)
    }

    private fun drawScaled(canvas: Canvas, bmp: Bitmap, r: RectF, scale: Float) {
        val w = bmp.width * scale
        val h = bmp.height * scale
        canvas.save()
        canvas.clipRect(r)
        canvas.drawBitmap(bmp, null, RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2), image)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val t = event.eventTime // when it happened, not when it arrived over the binder
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finger = event.getPointerId(0)
                lastY = event.y
                tracker = tracker.down(t, event.x / width, event.y / height)
            }
            MotionEvent.ACTION_MOVE -> {
                val p = event.findPointerIndex(finger)
                if (p < 0) return true
                tracker = tracker.move(t, event.getX(p) / width, event.getY(p) / height)
                if (app.state.focused == null) {
                    scrollPx = grid.clampScroll(scrollPx + lastY - event.getY(p), app.state.items.size, height.toFloat())
                }
                lastY = event.getY(p)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(i) != finger) return true
                finger = MotionEvent.INVALID_POINTER_ID
                handle(tracker.up(t, event.getX(i) / width, event.getY(i) / height))
            }
            MotionEvent.ACTION_CANCEL -> finger = MotionEvent.INVALID_POINTER_ID
        }
        invalidate()
        return true
    }

    private fun handle(gesture: Gesture) {
        val s = app.state
        when (gesture) {
            is Gesture.Tap ->
                if (s.focused != null) {
                    app.update(s.back())
                } else {
                    grid.indexAt(gesture.x * width, gesture.y * height, scrollPx, s.items.size)?.let { app.update(s.tap(it)) }
                }
            Gesture.FlickUp -> app.update(s.flickUp())
            Gesture.FlickDown -> app.update(s.flickDown())
            Gesture.Drag -> Unit
        }
    }

    private companion object {
        const val COLUMNS = 3
        const val HEADER_FRACTION = 0.12f
        const val GAP = 4f
        const val THUMB_PX = 256
        const val LARGE_PX = 1280
    }
}
