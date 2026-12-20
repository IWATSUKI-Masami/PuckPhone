package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene

/**
 * The frame to hold the puck to, as for a passport photo: an outline as large as the puck's face, shown in the air
 * where and how the puck should be held ([PuckPlace]), its TOP edge yellow. It turns green when the tracked puck
 * lies on it. On the main thread.
 */
class AlignFrame(context: Context, private val session: Session) {

    private val outline = Outline(context)
    private val panel = PanelEntity.create(
        session = session,
        view = outline,
        pixelDimensions = IntSize2d(WIDTH_PX, HEIGHT_PX),
        name = "align frame",
        pose = Pose(),
        parent = session.scene.activitySpace,
    ).also { it.setEnabled(false) }

    /** Shows the frame with its centre and axes at [frameToWorld] (the puck screen's axes, perception space). */
    fun show(frameToWorld: Rigid, matched: Boolean) {
        panel.setPose(session.activityPoseOf(frameToWorld))
        // AURA sizes a panel by its pixels: scaled to the face's width, as the puck screen is
        val shown = panel.size.width
        if (shown > 0f) panel.setScale((PuckFilm.FACE_WIDTH_MM / MM_PER_M).toFloat() / shown)
        outline.matched = matched
        if (!panel.isEnabled()) panel.setEnabled(true)
    }

    fun hide() {
        if (panel.isEnabled()) panel.setEnabled(false)
    }

    fun close() {
        runCatching { panel.dispose() }
    }

    private class Outline(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = TEXT_PX
        }
        private val box = RectF()

        var matched = false
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val inset = LINE_PX / 2
            box.set(inset, inset, width - inset, height - inset)
            paint.strokeWidth = LINE_PX
            paint.color = if (matched) MATCHED else FRAME
            canvas.drawRoundRect(box, CORNER_PX, CORNER_PX, paint)
            // TOP: the top edge in yellow, thicker
            paint.color = if (matched) MATCHED else TOP
            paint.strokeWidth = LINE_PX * 2
            canvas.drawLine(CORNER_PX, inset, width - CORNER_PX, inset, paint)
            text.color = paint.color
            canvas.drawText(if (matched) "OK" else "TOP", width / 2f, TEXT_PX * 1.6f, text)
        }
    }

    private companion object {
        // The face (58 x 131 mm) at 5 px/mm
        const val WIDTH_PX = 290
        const val HEIGHT_PX = 655
        const val MM_PER_M = 1000.0
        const val LINE_PX = 8f
        const val CORNER_PX = 30f
        const val TEXT_PX = 44f
        val FRAME = Color.WHITE
        val TOP = Color.rgb(255, 205, 0)
        val MATCHED = Color.rgb(60, 200, 90)
    }
}
