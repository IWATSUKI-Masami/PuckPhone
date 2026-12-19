package jp.smdlab.puckphone.demo.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View

/**
 * The remote on the puck: title and time, seek bar, ⏮ −10 ▶ +10 ⏭, a pad for fine seeking,
 * volume and chapters. Buttons act when the thumb lifts on them, as on a phone.
 */
class VideoRemoteView(context: Context, private val app: VideoApp) : View(context), Choreographer.FrameCallback {

    private val playback get() = app.playback

    /** What the thumb landed on, and the fine-seek state while it slides on the pad. */
    private var pressed: RemoteHit? = null
    private var scrub: Scrub? = null
    private var draggingTo: Long? = null
    /** The one thumb that drives the remote; a second one is ignored. */
    private var thumb = MotionEvent.INVALID_POINTER_ID

    private val bg = Color.rgb(248, 249, 251)
    private val ink = Color.rgb(25, 30, 40)
    private val accent = Color.rgb(0, 120, 255)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val listener: () -> Unit = { invalidate() }

    init {
        setBackgroundColor(bg)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        app.addListener(listener)
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        app.removeListener(listener)
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    /** Redraws every frame for the moving time and bar. */
    override fun doFrame(frameTimeNanos: Long) {
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        text.textSize = w * 0.055f
        center.textSize = w * 0.07f
    }

    override fun onDraw(canvas: Canvas) {
        val empty = app.emptyReason
        if (empty != null) return drawMessage(canvas, empty)
        drawHeader(canvas)
        drawBar(canvas, RemoteLayout.BAR_ROW, shownPosition().toFloat() / playback.durationMs.coerceAtLeast(1))
        drawButtons(canvas)
        drawPad(canvas)
        drawBar(canvas, RemoteLayout.VOLUME_ROW, playback.volume, label = "音量")
        drawChapters(canvas)
    }

    private fun shownPosition(): Long = draggingTo ?: playback.positionMs

    private fun drawHeader(canvas: Canvas) {
        val pad = width * 0.06f
        val title = playback.error ?: playback.current?.title ?: ""
        val title1 = TextUtilsEllipsize.ellipsize(title, text, width - 2 * pad)
        text.color = ink
        canvas.drawText(title1, pad, rowY(RemoteLayout.HEADER_ROW, 0.45f), text)
        text.color = Color.rgb(90, 100, 115)
        val position = "${TimeText.format(shownPosition())} / ${TimeText.format(playback.durationMs)}" +
            "   (${app.index + 1}/${app.videos.size})"
        canvas.drawText(position, pad, rowY(RemoteLayout.HEADER_ROW, 0.85f), text)
    }

    private fun drawBar(canvas: Canvas, row: ClosedFloatingPointRange<Float>, fraction: Float, label: String? = null) {
        val y = rowY(row, 0.5f)
        val left = width * RemoteLayout.BAR_LEFT
        val right = width * RemoteLayout.BAR_RIGHT
        val thick = height * 0.012f
        fill.color = Color.rgb(205, 212, 222)
        canvas.drawRoundRect(left, y - thick, right, y + thick, thick, thick, fill)
        val x = left + (right - left) * fraction.coerceIn(0f, 1f)
        fill.color = accent
        canvas.drawRoundRect(left, y - thick, x, y + thick, thick, thick, fill)
        canvas.drawCircle(x, y, thick * 2.6f, fill)
        if (label != null) {
            text.color = Color.rgb(90, 100, 115)
            canvas.drawText(label, left, y - thick * 3.5f, text)
        }
    }

    private fun drawButtons(canvas: Canvas) {
        val n = RemoteLayout.BUTTONS.size
        val top = height * RemoteLayout.BUTTON_ROW.start
        val bottom = height * RemoteLayout.BUTTON_ROW.endInclusive
        RemoteLayout.BUTTONS.forEachIndexed { i, hit ->
            val r = RectF(width * i / n + 6f, top, width * (i + 1) / n - 6f, bottom)
            val isDown = pressed == hit
            val isMain = hit == RemoteHit.PlayPause
            fill.color = if (isDown) accent else if (isMain) Color.rgb(225, 236, 255) else Color.WHITE
            canvas.drawRoundRect(r, r.width() * 0.2f, r.width() * 0.2f, fill)
            center.color = if (isDown) Color.WHITE else ink
            center.textSize = width * if (isMain) 0.09f else 0.06f
            canvas.drawText(buttonLabel(hit), r.centerX(), r.centerY() + center.textSize * 0.35f, center)
        }
    }

    private fun buttonLabel(hit: RemoteHit): String = when (hit) {
        RemoteHit.PlayPause -> if (playback.isPlaying) "❚❚" else "▶"
        is RemoteHit.Skip -> if (hit.deltaMs < 0) "−10" else "+10"
        is RemoteHit.Video -> if (hit.delta < 0) "⏮" else "⏭"
        else -> ""
    }

    private fun drawPad(canvas: Canvas) {
        val r = rowRect(RemoteLayout.PAD_ROW, inset = width * 0.04f)
        fill.color = if (scrub != null) Color.rgb(225, 236, 255) else Color.rgb(238, 241, 245)
        canvas.drawRoundRect(r, r.height() * 0.12f, r.height() * 0.12f, fill)
        center.color = Color.rgb(90, 100, 115)
        center.textSize = width * 0.05f
        val hint = if (scrub != null) TimeText.format(shownPosition()) else "← なぞって細かく送る →"
        if (scrub != null) {
            center.color = accent
            center.textSize = width * 0.11f
        }
        canvas.drawText(hint, r.centerX(), r.centerY() + center.textSize * 0.35f, center)
    }

    private fun drawChapters(canvas: Canvas) {
        val starts = Chapters.starts(playback.durationMs, RemoteLayout.CHAPTERS)
        val current = Chapters.indexAt(starts, shownPosition())
        val n = RemoteLayout.CHAPTERS
        val top = height * RemoteLayout.CHAPTER_ROW.start
        val bottom = height * RemoteLayout.CHAPTER_ROW.endInclusive
        for (i in 0 until n) {
            val r = RectF(width * i / n + 4f, top, width * (i + 1) / n - 4f, bottom)
            fill.color = when {
                pressed == RemoteHit.Chapter(i) -> accent
                i == current -> Color.rgb(225, 236, 255)
                else -> Color.WHITE
            }
            canvas.drawRoundRect(r, 12f, 12f, fill)
            center.color = if (pressed == RemoteHit.Chapter(i)) Color.WHITE else ink
            center.textSize = width * 0.04f
            canvas.drawText("${i + 1}", r.centerX(), r.centerY() - center.textSize * 0.2f, center)
            canvas.drawText(starts.getOrNull(i)?.let(TimeText::format) ?: "", r.centerX(), r.centerY() + center.textSize, center)
        }
    }

    private fun drawMessage(canvas: Canvas, message: String) {
        val pad = (width * 0.08f).toInt()
        text.color = ink
        val layout = StaticLayout.Builder.obtain(message, 0, message.length, text, width - 2 * pad)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        canvas.save()
        canvas.translate(pad.toFloat(), height * 0.3f)
        layout.draw(canvas)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                thumb = event.getPointerId(0)
                down(event.x / width, event.y / height)
            }
            MotionEvent.ACTION_MOVE -> {
                val p = event.findPointerIndex(thumb)
                if (p >= 0) move(event.getX(p) / width)
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP ->
                if (event.getPointerId(i) == thumb) up(event.getX(i) / width, event.getY(i) / height)
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        invalidate()
        return true
    }

    private fun down(x: Float, y: Float) {
        val hit = RemoteLayout.hitAt(x, y) ?: return
        pressed = hit
        when (hit) {
            RemoteHit.SeekBar -> seekBarTo(x, exact = false)
            RemoteHit.ScrubPad -> scrub = Scrub(x, playback.positionMs)
            RemoteHit.Volume -> playback.setVolume(RemoteLayout.barFraction(x))
            else -> Unit
        }
    }

    private fun move(x: Float) {
        when (pressed) {
            RemoteHit.SeekBar -> seekBarTo(x, exact = false)
            RemoteHit.ScrubPad -> scrub?.let { s ->
                val to = s.positionAt(x, playback.durationMs)
                draggingTo = to
                playback.seekTo(to, exact = false)
            }
            RemoteHit.Volume -> playback.setVolume(RemoteLayout.barFraction(x))
            else -> Unit
        }
    }

    private fun up(x: Float, y: Float) {
        val hit = pressed
        when (hit) {
            RemoteHit.SeekBar, RemoteHit.ScrubPad -> draggingTo?.let { playback.seekTo(it, exact = true) }
            // A button acts only if the thumb lifts on it
            else -> if (hit != null && RemoteLayout.hitAt(x, y) == hit) act(hit)
        }
        cancel()
    }

    private fun cancel() {
        thumb = MotionEvent.INVALID_POINTER_ID
        pressed = null
        scrub = null
        draggingTo = null
    }

    private fun act(hit: RemoteHit) {
        when (hit) {
            RemoteHit.PlayPause -> playback.toggle()
            is RemoteHit.Skip -> playback.seekTo(playback.positionMs + hit.deltaMs, exact = true)
            is RemoteHit.Video -> app.select(hit.delta)
            is RemoteHit.Chapter -> Chapters.starts(playback.durationMs, RemoteLayout.CHAPTERS)
                .getOrNull(hit.index)?.let { playback.seekTo(it, exact = true) }
            RemoteHit.SeekBar, RemoteHit.ScrubPad, RemoteHit.Volume -> Unit
        }
    }

    private fun seekBarTo(x: Float, exact: Boolean) {
        val to = (RemoteLayout.barFraction(x) * playback.durationMs).toLong()
        draggingTo = to
        playback.seekTo(to, exact)
    }

    private fun rowY(row: ClosedFloatingPointRange<Float>, at: Float) =
        height * (row.start + (row.endInclusive - row.start) * at)

    private fun rowRect(row: ClosedFloatingPointRange<Float>, inset: Float) =
        RectF(inset, height * row.start, width - inset, height * row.endInclusive)
}

/** One-line titles: cut with an ellipsis to fit. */
private object TextUtilsEllipsize {
    fun ellipsize(s: String, paint: TextPaint, width: Float): String =
        android.text.TextUtils.ellipsize(s, paint, width, android.text.TextUtils.TruncateAt.END).toString()
}
