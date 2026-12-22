package jp.smdlab.puckphone.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import java.io.OutputStream

/** A pattern as an A4 sheet to print at its actual size, as tools/make_puck_film.py makes the app's own. */
object PatternSheet {
    private const val PT_PER_MM = 72f / 25.4f
    private const val PAGE_WIDTH_PT = 595
    private const val PAGE_HEIGHT_PT = 842
    private const val CORNER_MM = 6f
    private const val TOP_MM = 26f
    private const val LEFT_MM = 9f
    private const val GAP_MM = 3.5f

    /** The film's outlines (mm); each shows the middle of the same frame. */
    private val SIZES = listOf(56f to 129f, 58f to 131f, 60f to 133f)

    /** Where the frame's image lies for an outline at ([x], [y]) of [w] x [h] mm: its middle in the outline's. */
    fun frameAt(x: Float, y: Float, w: Float, h: Float): FloatArray {
        val frameW = PatternQuality.WIDTH_PX / PatternQuality.PX_PER_MM.toFloat()
        val frameH = PatternQuality.HEIGHT_PX / PatternQuality.PX_PER_MM.toFloat()
        return floatArrayOf(x - (frameW - w) / 2, y - (frameH - h) / 2, frameW, frameH)
    }

    fun write(pattern: Bitmap, label: String, out: OutputStream) {
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, 1).create())
            page.canvas.scale(PT_PER_MM, PT_PER_MM)
            draw(page.canvas, pattern, label)
            pdf.finishPage(page)
            pdf.writeTo(out)
        } finally {
            pdf.close()
        }
    }

    /** In mm. */
    private fun draw(canvas: Canvas, pattern: Bitmap, label: String) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 3.6f }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 2.6f; color = 0xFF707070.toInt() }
        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.2f
            color = 0xFF808080.toInt()
            pathEffect = DashPathEffect(floatArrayOf(1.5f, 1f), 0f)
        }
        canvas.drawText("PuckPhone のフィルム：$label", LEFT_MM, 12f, text)
        canvas.drawText("実寸（100 %）で印刷し、合う大きさを 1 枚切って、TOP をパックの上の端に向けて貼る。", LEFT_MM, 17f, small)
        var x = LEFT_MM
        for ((w, h) in SIZES) {
            val outline = Path().apply { addRoundRect(RectF(x, TOP_MM, x + w, TOP_MM + h), CORNER_MM, CORNER_MM, Path.Direction.CW) }
            val (left, top, width, height) = frameAt(x, TOP_MM, w, h)
            canvas.save()
            canvas.clipPath(outline)
            canvas.drawBitmap(pattern, null, RectF(left, top, left + width, top + height), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            canvas.drawPath(outline, cut)
            canvas.drawText("TOP ^", x + w / 2 - 4, TOP_MM - 1.5f, small)
            canvas.drawText("%.0f x %.0f mm".format(w, h), x, TOP_MM + h + 4, small)
            x += w + GAP_MM
        }
        drawScale(canvas, small)
    }

    private fun drawScale(canvas: Canvas, small: Paint) {
        val y = 180f
        val line = Paint().apply { strokeWidth = 0.25f }
        canvas.drawLine(LEFT_MM, y, LEFT_MM + 100, y, line)
        for (i in 0..10) canvas.drawLine(LEFT_MM + i * 10, y - (if (i % 5 == 0) 2.5f else 1.5f), LEFT_MM + i * 10, y, line)
        canvas.drawText("100 mm：定規で確かめる", LEFT_MM + 103, y + 1, small)
    }
}
