package jp.smdlab.puckphone.host

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where and how to hold the puck for one round of aligning by finger, and its picture: the puck as the eyes see it
 * in the glasses' view, at its distance, side and tilt. Rounds at different distances, sides and tilts tell a turn
 * of the calibration from a shift. [panelToHead] is where the frame to hold the puck to is shown ([AlignFrame]).
 */
class PuckPlace(
    val label: String,
    /** Across the view, -1 (left edge) to 1 (right edge). */
    val across: Float,
    val distanceM: Float,
    /** The face turned to the right (its right edge away from the eyes). */
    val yawDeg: Float,
    /** The face's TOP tipped away from the eyes. */
    val pitchDeg: Float,
) {
    /** The puck screen's axes (x right, y up, z toward the eyes) at this place, in the head's (x right, y up, z back). */
    fun panelToHead(): Rigid {
        val h = across * MAX_ACROSS * distanceM * tan(Math.toRadians(HALF_VIEW_DEG)).toFloat()
        val v = BELOW * distanceM
        // Turned about its own up axis (right edge away), then tipped about its own across axis (top away)
        val yaw = Math.toRadians(yawDeg.toDouble()) / 2
        val pitch = -Math.toRadians(pitchDeg.toDouble()) / 2
        val turn = Rigid.fromQuaternion(0.0, sin(yaw), 0.0, cos(yaw), DoubleArray(3)) *
            Rigid.fromQuaternion(sin(pitch), 0.0, 0.0, cos(pitch), DoubleArray(3))
        return Rigid(turn.rotation, doubleArrayOf(h.toDouble(), v.toDouble(), -distanceM.toDouble()))
    }

    /** Draws the view as a frame with the puck in it, and the label under it. */
    fun draw(canvas: Canvas, box: RectF, fill: Paint, stroke: Paint, text: Paint) {
        text.textSize = box.height() * LABEL_SIZE
        val view = RectF(box.left, box.top, box.right, box.bottom - text.textSize * LABEL_ROOM)
        stroke.color = GREY
        stroke.strokeWidth = 2f
        canvas.drawRoundRect(view, VIEW_CORNER_PX, VIEW_CORNER_PX, stroke)
        stroke.strokeWidth = 1f
        canvas.drawLine(view.centerX(), view.top, view.centerX(), view.bottom, stroke)
        canvas.drawLine(view.left, view.centerY(), view.right, view.centerY(), stroke)

        // A pinhole as wide as the view's half angle: the face's corners turned, moved out, and projected
        val focal = view.width() / 2 / tan(Math.toRadians(HALF_VIEW_DEG)).toFloat()
        val centreX = across * MAX_ACROSS * distanceM * tan(Math.toRadians(HALF_VIEW_DEG)).toFloat()
        val corners = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (sx, sy) ->
            project(sx * FACE_HALF_W_M, sy * FACE_HALF_H_M, centreX, focal, view)
        }
        val path = Path().apply {
            moveTo(corners[0].first, corners[0].second)
            corners.drop(1).forEach { lineTo(it.first, it.second) }
            close()
        }
        fill.color = FILM
        canvas.drawPath(path, fill)
        // TOP: the top edge drawn thick and yellow
        stroke.color = TOP
        stroke.strokeWidth = 5f
        canvas.drawLine(corners[0].first, corners[0].second, corners[1].first, corners[1].second, stroke)

        text.color = DARK_GREY
        text.textAlign = Paint.Align.CENTER
        canvas.drawText(label, box.centerX(), box.bottom - text.textSize * 0.2f, text)
    }

    /** A point of the face (x right, y down, metres from its centre) as the eyes see it, in the view's px. */
    private fun project(x: Float, y: Float, centreX: Float, focal: Float, view: RectF): Pair<Float, Float> {
        val pitch = Math.toRadians(pitchDeg.toDouble())
        val yaw = Math.toRadians(yawDeg.toDouble())
        // Pitch: the top (y < 0) goes away (z grows). Yaw: the right edge (x > 0) goes away.
        val y1 = y * cos(pitch)
        val z1 = -y * sin(pitch)
        val x2 = x * cos(yaw)
        val z2 = z1 + x * sin(yaw)
        val depth = (distanceM + z2).toFloat()
        val px = view.centerX() + focal * (centreX + x2.toFloat()) / depth
        val py = view.centerY() + focal * (y1.toFloat() - BELOW * distanceM) / depth
        return px to py
    }

    private companion object {
        // Plain ARGB ints: no Android call, so the place's pose can be tested on the JVM
        const val FILM = 0xFF2D2D34.toInt()
        const val TOP = 0xFFFFCD00.toInt()
        const val GREY = 0xFF888888.toInt()
        const val DARK_GREY = 0xFF444444.toInt()
        /** The puck held a little below the eyes' line (as a part of its distance: about 7°). */
        const val BELOW = -0.12f
        const val FACE_HALF_W_M = 0.029f
        const val FACE_HALF_H_M = 0.0655f
        /** About the camera's half angle across: where the puck still is in view. */
        const val HALF_VIEW_DEG = 30.0
        /** A puck "at the edge" stays this far in, so the film is still whole in view. */
        const val MAX_ACROSS = 0.6f
        const val LABEL_SIZE = 0.11f
        const val LABEL_ROOM = 1.4f
        const val VIEW_CORNER_PX = 12f
    }
}
