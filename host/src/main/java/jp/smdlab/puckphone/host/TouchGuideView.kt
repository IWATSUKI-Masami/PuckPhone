package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * The guide while aligning by finger: the film's targets, the one to touch next with a finger drawn on it the way
 * to lay the real one (nail tip on the cross, pointing to TOP), and how far through the hold it is.
 * On the puck screen ([detailed] false) it covers the face as the film does, so the marks lie on the printed ones;
 * in the main window ([detailed] true) the face is drawn small, with a side view of the finger, where and how to hold the
 * puck in view ([PuckPlace]), and the steps in words.
 */
class TouchGuideView(context: Context, private val detailed: Boolean) : View(context) {

    /**
     * The targets in mm from the face's centre (x right, y down), the one to touch ([targetsMm]'s size when done),
     * the hold (0 to 1), a status line, and the round (from 0) of [rounds] with where to hold the puck for it.
     */
    data class Guide(
        val targetsMm: List<Pair<Double, Double>>,
        val next: Int,
        val held: Float,
        val note: String,
        val round: Int = 0,
        val rounds: Int = 1,
        val place: PuckPlace? = null,
        /** The puck is still to be held to the round's frame in the air; no target yet. */
        val placing: Boolean = false,
    )

    var guide: Guide? = null
        set(value) {
            field = value
            invalidate()
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val g = guide ?: return
        if (detailed) drawDetailed(canvas, g) else drawOnPuck(canvas, g)
    }

    /** On the puck screen: the view is the face, so mm map to px by its width. */
    private fun drawOnPuck(canvas: Canvas, g: Guide) {
        canvas.drawColor(COVER)
        val scale = width / PuckFilm.FACE_WIDTH_MM.toFloat()
        drawTargets(canvas, g, width / 2f, height / 2f, scale)
        text.color = Color.WHITE
        text.textSize = ON_PUCK_TEXT_PX
        text.textAlign = Paint.Align.CENTER
        val title = when {
            g.next >= g.targetsMm.size -> "おわり"
            g.placing -> "枠に合わせる"
            else -> "${g.round + 1}-${g.next + 1}"
        }
        // Between the top targets and the middle one, clear of the drawn finger
        canvas.drawText(title, width / 2f, height * TITLE_AT, text)
    }

    /** In the main window: the face on the left, the side view and the words on the right. */
    private fun drawDetailed(canvas: Canvas, g: Guide) {
        canvas.drawColor(Color.WHITE)
        val pad = height * PAD
        // Room above the face for its TOP label
        val top = pad + height * SMALL_TEXT * 1.2f
        val scale = (height - top - pad) / PuckFilm.FACE_HEIGHT_MM.toFloat()
        val faceW = PuckFilm.FACE_WIDTH_MM.toFloat() * scale
        val faceH = PuckFilm.FACE_HEIGHT_MM.toFloat() * scale
        val cx = pad + faceW / 2
        val cy = top + faceH / 2
        // The puck's face as the film looks: dark, rounded, TOP marked
        fill.color = FILM
        canvas.drawRoundRect(RectF(cx - faceW / 2, cy - faceH / 2, cx + faceW / 2, cy + faceH / 2), CORNER_MM * scale, CORNER_MM * scale, fill)
        drawTargets(canvas, g, cx, cy, scale)
        text.color = Color.DKGRAY
        text.textAlign = Paint.Align.CENTER
        text.textSize = height * SMALL_TEXT
        canvas.drawText("TOP ▲", cx, top - height * SMALL_TEXT * 0.3f, text)

        val left = pad * 2 + faceW
        val middle = left + (width - pad - left) / 2
        drawSideView(canvas, RectF(left, pad, middle - pad, height * SIDE_VIEW_BOTTOM))
        g.place?.draw(canvas, RectF(middle + pad, pad, width - pad, height * SIDE_VIEW_BOTTOM), fill, stroke, text)
        drawWords(canvas, g, left, height * SIDE_VIEW_BOTTOM + pad)
    }

    private fun drawTargets(canvas: Canvas, g: Guide, cx: Float, cy: Float, scale: Float) {
        val r = TARGET_RADIUS_MM * scale
        // While the puck is held to the frame no target is to be touched yet
        val active = if (g.placing) -1 else g.next
        // The finger first, so every target's ring and number stay on top of it
        g.targetsMm.getOrNull(active)?.let { (xMm, yMm) -> drawFinger(canvas, cx + xMm.toFloat() * scale, cy + yMm.toFloat() * scale, scale) }
        g.targetsMm.forEachIndexed { i, (xMm, yMm) ->
            val x = cx + xMm.toFloat() * scale
            val y = cy + yMm.toFloat() * scale
            val colour = when {
                i < g.next -> DONE
                i == active -> NEXT
                else -> WAITING
            }
            stroke.strokeWidth = (if (i == active) 0.8f else 0.5f) * scale
            stroke.color = colour
            canvas.drawCircle(x, y, r, stroke)
            if (i == active) {
                stroke.strokeWidth = 0.3f * scale
                canvas.drawLine(x - r * 1.3f, y, x + r * 1.3f, y, stroke)
                canvas.drawLine(x, y - r * 1.3f, x, y + r * 1.3f, stroke)
                if (g.held > 0f) {
                    stroke.color = DONE
                    stroke.strokeWidth = 1.2f * scale
                    val ring = r + 1.5f * scale
                    canvas.drawArc(RectF(x - ring, y - ring, x + ring, y + ring), -90f, 360f * g.held, false, stroke)
                }
            }
            if (i < g.next) {
                fill.color = DONE
                canvas.drawCircle(x, y, r * 0.45f, fill)
            }
            text.color = colour
            text.textAlign = Paint.Align.CENTER
            text.textSize = NUMBER_MM * scale
            canvas.drawText("${i + 1}", x - r - NUMBER_MM * 0.45f * scale, y - r * 0.6f, text)
        }
    }

    /**
     * The finger laid toward TOP as the eyes see it, looking at the face: its tip (and nail) on the cross, the rest
     * toward the bottom, its length shortened as a finger laid at [FINGER_ANGLE_DEG] looks.
     */
    private fun drawFinger(canvas: Canvas, x: Float, y: Float, scale: Float) {
        val half = FINGER_WIDTH_MM / 2 * scale
        fill.color = SKIN
        canvas.drawRoundRect(RectF(x - half, y - NAIL_OVER_MM * scale, x + half, y + SEEN_FINGER_LENGTH_MM * scale), half, half, fill)
        stroke.color = Color.WHITE
        stroke.strokeWidth = 0.3f * scale
        canvas.drawRoundRect(RectF(x - half, y - NAIL_OVER_MM * scale, x + half, y + SEEN_FINGER_LENGTH_MM * scale), half, half, stroke)
        val nailHalf = NAIL_WIDTH_MM / 2 * scale
        fill.color = NAIL
        canvas.drawRoundRect(RectF(x - nailHalf, y - NAIL_OVER_MM * scale + scale, x + nailHalf, y + SEEN_NAIL_LENGTH_MM * scale), nailHalf, nailHalf, fill)
    }

    /** From the side: the puck, the film on it, and the finger laid at about 40° with its nail tip on the film. */
    private fun drawSideView(canvas: Canvas, box: RectF) {
        val surfaceY = box.top + box.height() * 0.62f
        fill.color = PUCK
        canvas.drawRect(box.left, surfaceY, box.right, surfaceY + box.height() * 0.22f, fill)
        fill.color = FILM
        canvas.drawRect(box.left, surfaceY - 3f, box.right, surfaceY + 2f, fill)
        val touchX = box.left + box.width() * 0.3f
        val angle = Math.toRadians(FINGER_ANGLE_DEG)
        val length = box.width() * 0.62f
        // The finger runs from the touch point away from TOP (right) and up
        val endX = touchX + (length * cos(angle)).toFloat()
        val endY = surfaceY - (length * sin(angle)).toFloat()
        val thickness = box.height() * 0.2f
        stroke.color = SKIN_SOLID
        stroke.strokeWidth = thickness
        stroke.strokeCap = Paint.Cap.ROUND
        val tipX = touchX + (thickness / 2 * cos(angle) - thickness / 2 * sin(angle)).toFloat()
        val tipY = surfaceY - (thickness / 2 * sin(angle) + thickness / 2 * cos(angle)).toFloat()
        canvas.drawLine(tipX, tipY, endX, endY, stroke)
        stroke.strokeCap = Paint.Cap.BUTT
        // The nail along the finger's top side, its tip at the touch point
        stroke.color = NAIL
        stroke.strokeWidth = thickness * 0.25f
        val nailLength = thickness * 1.3f
        val nx = (-sin(angle)).toFloat() * thickness * 0.38f
        val ny = (-cos(angle)).toFloat() * thickness * 0.38f
        canvas.drawLine(touchX + nx * 0.2f, surfaceY + ny * 0.2f - 2f,
            touchX + nx + (nailLength * cos(angle)).toFloat(), surfaceY + ny - (nailLength * sin(angle)).toFloat(), stroke)
        // The cross on the film, and the labels
        stroke.color = NEXT
        stroke.strokeWidth = 3f
        canvas.drawLine(touchX, surfaceY - 10f, touchX, surfaceY + 10f, stroke)
        text.color = Color.DKGRAY
        text.textSize = box.height() * 0.13f
        text.textAlign = Paint.Align.LEFT
        canvas.drawText("◀ TOP", box.left, box.top + text.textSize, text)
        canvas.drawText("約 ${FINGER_ANGLE_DEG.toInt()}°", touchX + box.width() * 0.2f, surfaceY - box.height() * 0.06f, text)
        text.textAlign = Paint.Align.CENTER
        canvas.drawText("爪の先", touchX, surfaceY + box.height() * 0.36f, text)
    }

    private fun drawWords(canvas: Canvas, g: Guide, left: Float, top: Float) {
        text.textAlign = Paint.Align.LEFT
        text.color = Color.BLACK
        text.textSize = height * BIG_TEXT
        val done = g.next >= g.targetsMm.size
        val title = when {
            done -> "指で合わせる：おわり"
            g.placing -> "指で合わせる：${g.round + 1}/${g.rounds} か所目、枠に合わせる"
            else -> "指で合わせる：${g.round + 1}/${g.rounds} か所目、印 ${g.next + 1}"
        }
        canvas.drawText(title, left, top + text.textSize, text)
        text.textSize = height * SMALL_TEXT
        val lines = when {
            done -> emptyList()
            g.placing -> listOf("パックの場所と向き（右上の図）：${g.place?.label ?: ""}") + PLACING_STEPS
            else -> STEPS
        }
        var y = top + height * BIG_TEXT * 1.9f
        (lines + g.note).forEach { line ->
            canvas.drawText(line, left, y, text)
            y += text.textSize * 1.45f
        }
    }

    private companion object {
        /**
         * Over the app on the puck screen while aligning: opaque, so the app is hidden, and black, which the glasses
         * show as nothing, so the real film and its crosses are seen through it with only the guide's marks on them.
         */
        val COVER = Color.BLACK
        val FILM = Color.rgb(45, 45, 52)
        val PUCK = Color.rgb(120, 120, 128)
        val DONE = Color.rgb(60, 200, 90)
        val NEXT = Color.rgb(255, 205, 0)
        val WAITING = Color.rgb(170, 170, 170)
        val SKIN = Color.argb(130, 255, 190, 150)
        val SKIN_SOLID = Color.rgb(240, 180, 140)
        val NAIL = Color.rgb(255, 228, 220)

        // Sizes in mm on the face (the film's targets are 10 mm across)
        const val TARGET_RADIUS_MM = 5f
        const val NUMBER_MM = 6f
        const val CORNER_MM = 6f
        const val FINGER_WIDTH_MM = 15f
        const val FINGER_LENGTH_MM = 50f
        const val NAIL_WIDTH_MM = 9f
        const val NAIL_LENGTH_MM = 9f
        /** The finger's end reaches a little past the cross: the nail's tip touches it as the finger is laid. */
        const val NAIL_OVER_MM = 1.5f
        const val FINGER_ANGLE_DEG = 40.0
        private val FORESHORTENED = cos(Math.toRadians(FINGER_ANGLE_DEG)).toFloat()
        val SEEN_FINGER_LENGTH_MM = FINGER_LENGTH_MM * FORESHORTENED
        val SEEN_NAIL_LENGTH_MM = NAIL_LENGTH_MM * FORESHORTENED

        // On the puck screen
        const val ON_PUCK_TEXT_PX = 64f
        const val TITLE_AT = 0.3f

        // In the main window, as parts of the guide's height
        const val PAD = 0.04f
        const val SIDE_VIEW_BOTTOM = 0.42f
        const val BIG_TEXT = 0.07f
        const val SMALL_TEXT = 0.05f

        val PLACING_STEPS = listOf(
            "1. 空中に出る枠（黄色い辺が TOP）に、パックを重ねる。頭は止める",
            "2. 重なると枠が緑になる。0.5 秒そのままで、印を触る段に進む",
        )
        val STEPS = listOf(
            "1. パックを枠に合わせた場所のまま止める。頭も止める",
            "2. もう片方の手の人差し指を、TOP に向けて約 40° に寝かせる",
            "3. 爪の先を、黄色い十字（指の形の先）に軽く当てる。押さない",
            "4. じっとすると緑の輪が一周して、次の印に進む",
        )
    }
}
