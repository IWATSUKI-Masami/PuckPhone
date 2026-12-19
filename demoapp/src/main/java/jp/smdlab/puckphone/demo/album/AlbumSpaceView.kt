package jp.smdlab.puckphone.demo.album

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * The photo flicked out of the puck, large in space. Black around it, which AURA's see-through
 * glasses show as nothing: the photo floats on its own.
 */
class AlbumSpaceView(context: Context, private val app: AlbumApp) : View(context) {

    private val image = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        setBackgroundColor(Color.BLACK)
    }

    override fun onDraw(canvas: Canvas) {
        val p = app.state.inSpace ?: return
        val bmp = app.image(p, LARGE_PX) { invalidate() } ?: return
        val scale = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        val w = bmp.width * scale
        val h = bmp.height * scale
        canvas.drawBitmap(bmp, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), image)
    }

    private companion object {
        const val LARGE_PX = 1280
    }
}
