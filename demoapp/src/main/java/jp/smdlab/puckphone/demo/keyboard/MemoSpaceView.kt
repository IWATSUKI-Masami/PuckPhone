package jp.smdlab.puckphone.demo.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View

/**
 * The memo's text, large, on the panel in space: typed on the puck, read in front of you.
 * Light colours, as dark ones show through on AURA's see-through glasses.
 */
class MemoSpaceView(context: Context) : View(context) {

    private var text = ""

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 28, 40) }
    private val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(140, 150, 165) }

    init {
        setBackgroundColor(Color.rgb(250, 251, 253))
    }

    fun show(text: String) {
        this.text = text
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        textPaint.textSize = h * 0.09f
        hintPaint.textSize = h * 0.06f
    }

    override fun onDraw(canvas: Canvas) {
        val pad = width * 0.05f
        if (text.isEmpty()) {
            canvas.drawText("パックのキーボードで入力すると、ここに出ます", pad, pad + hintPaint.textSize, hintPaint)
            return
        }
        val shown = text + "▏"
        val layout = StaticLayout.Builder.obtain(shown, 0, shown.length, textPaint, (width - 2 * pad).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
        canvas.save()
        canvas.clipRect(pad, pad, width - pad, height - pad)
        // Keep the newest line in view
        val overflow = (layout.height - (height - 2 * pad)).coerceAtLeast(0f)
        canvas.translate(pad, pad - overflow)
        layout.draw(canvas)
        canvas.restore()
    }
}
