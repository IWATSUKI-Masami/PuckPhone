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
 * The guide while aligning by finger: the film's targets and the one to touch next.
 * On the puck screen ([detailed] false) it covers the face as the film does and draws only a ring around the next
 * target, wider than the printed one, so the real cross stays in sight; in the main window ([detailed] true) the face
 * is drawn small with every target, with a side view of the finger, where and how to hold the puck in view
 * ([PuckPlace]), and the steps in words.
 */
class TouchGuideView(context: Context, private val detailed: Boolean) : View(context) {

    /**
     * The targets in mm from the face's centre (x right, y down), the one to touch ([targetsMm]'s size when done),
     * a status line, and the round (from 0) of [rounds] with where to hold the puck for it.
     */
    data class Guide(
        val targetsMm: List<Pair<Double, Double>>,
        val next: Int,
        val note: String,
        val round: Int = 0,
        val rounds: Int = 1,
        val place: PuckPlace? = null,
        /** The puck is still to be held to the round's frame in the air; no target yet. */
        val placing: Boolean = false,
        /** The trackpad feels the finger on the film: the next target's ring turns green. */
        val touching: Boolean = false,
        /** Only showing the film (the pad's check): no target is to be touched, and nothing is done. */
        val probing: Boolean = false,
    )

    var guide: Guide? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Where the pad's pointer is on this view (px), shown as a bright cross; null: not shown. */
    var pointer: Pair<Float, Float>? = null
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
        drawNextOnPuck(canvas, g, width / 2f, height / 2f, scale)
        pointer?.let { (x, y) ->
            stroke.color = Color.WHITE
            stroke.strokeWidth = ON_PUCK_LINE_MM * 2 * scale
            canvas.drawCircle(x, y, ON_PUCK_RING_MM * scale, stroke)
            canvas.drawLine(x - ON_PUCK_RING_MM * 2 * scale, y, x + ON_PUCK_RING_MM * 2 * scale, y, stroke)
            canvas.drawLine(x, y - ON_PUCK_RING_MM * 2 * scale, x, y + ON_PUCK_RING_MM * 2 * scale, stroke)
        }
        text.color = Color.WHITE
        text.textSize = ON_PUCK_TEXT_PX
        text.textAlign = Paint.Align.CENTER
        val title = when {
            g.probing -> "パッドの確認"
            g.next >= g.targetsMm.size -> "おわり"
            g.placing -> "枠に合わせる"
            else -> "${g.round + 1}-${g.next + 1}"
        }
        // Between the top targets and the middle one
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

    /**
     * On the puck: only the next target, a thin ring outside the printed one and its number beside it, so nothing is
     * drawn over the real cross (none while the puck is held to the frame).
     */
    private fun drawNextOnPuck(canvas: Canvas, g: Guide, cx: Float, cy: Float, scale: Float) {
        if (g.placing) return
        val (xMm, yMm) = g.targetsMm.getOrNull(g.next) ?: return
        val x = cx + xMm.toFloat() * scale
        val y = cy + yMm.toFloat() * scale
        val r = ON_PUCK_RING_MM * scale
        // Dim: it lies over the film's own cross, which has to be seen through it
        stroke.color = if (g.touching) ON_PUCK_DONE else ON_PUCK_NEXT
        stroke.strokeWidth = ON_PUCK_LINE_MM * scale
        canvas.drawCircle(x, y, r, stroke)
        text.color = ON_PUCK_NEXT
        // Toward the face's middle, where there is room (the targets at the edges have none outside)
        text.textAlign = if (xMm > 0) Paint.Align.RIGHT else Paint.Align.LEFT
        text.textSize = NUMBER_MM * scale
        val side = if (xMm > 0) -1f else 1f
        canvas.drawText("${g.next + 1}", x + side * (r + 1.5f * scale), y + NUMBER_MM * 0.35f * scale, text)
    }

    /** In the main window: every target, done ones filled, the next one with its cross. */
    private fun drawTargets(canvas: Canvas, g: Guide, cx: Float, cy: Float, scale: Float) {
        val r = TARGET_RADIUS_MM * scale
        // While the puck is held to the frame no target is to be touched yet
        val active = if (g.placing) -1 else g.next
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

    /** From the side: the puck, the film on it, and the finger laid at about 40° with the pad of its tip on the film. */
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
        canvas.drawText("横から見た指", box.left, box.top + text.textSize, text)
        canvas.drawText("約 ${FINGER_ANGLE_DEG.toInt()}°", touchX + box.width() * 0.2f, surfaceY - box.height() * 0.06f, text)
        text.textAlign = Paint.Align.CENTER
        canvas.drawText("指の腹の先端", touchX, surfaceY + box.height() * 0.36f, text)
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
        val ON_PUCK_NEXT = Color.rgb(110, 88, 0)
        val ON_PUCK_DONE = Color.rgb(25, 90, 40)
        val WAITING = Color.rgb(170, 170, 170)
        val SKIN_SOLID = Color.rgb(240, 180, 140)
        val NAIL = Color.rgb(255, 228, 220)

        // Sizes in mm on the face (the film's targets are 10 mm across)
        const val TARGET_RADIUS_MM = 5f
        const val NUMBER_MM = 6f
        const val CORNER_MM = 6f
        const val FINGER_ANGLE_DEG = 40.0
        /** On the puck: the next target's ring, outside the printed ring (5 mm) and its cross, and its line. */
        const val ON_PUCK_RING_MM = 7.5f
        const val ON_PUCK_LINE_MM = 0.5f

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
            "2. 近づくと印を触れる。重なると枠が緑になる",
        )
        val STEPS = listOf(
            "1. 人差し指を、触る手の側から横向きに約 40° に寝かせる",
            "2. パックを枠から外したまま、指の腹の先端を十字に置く",
            "3. 指を置いたまま、パックを空中の枠に合わせる（OK・緑）",
            "4. OK のまま 0.6 秒止めると取れて、輪が次の印に移る",
        )
    }
}
