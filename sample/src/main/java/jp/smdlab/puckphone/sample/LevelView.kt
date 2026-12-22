package jp.smdlab.puckphone.sample

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import jp.smdlab.puckphone.sdk.GravityListener

/** The bubble, which rises to the puck's higher side. Implementing [GravityListener] is all it takes to get the tilt. */
@SuppressLint("ViewConstructor")
class LevelView(
    context: Context,
    private var zero: Tilt,
    private val onZero: (Tilt) -> Unit,
    private val onTilt: (Tilt) -> Unit,
) : View(context), GravityListener {
    private var measured = Tilt.FLAT

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.rgb(90, 110, 140)
    }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(60, 190, 110) }

    init {
        // Bright, as AURA shows dark colours as see-through
        setBackgroundColor(Color.rgb(230, 245, 235))
    }

    override fun onGravity(x: Float, y: Float, z: Float) {
        measured = Tilt.of(x, y, z)
        update()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            zero = measured
            onZero(zero)
            update()
        }
        return true
    }

    private fun update() {
        onTilt(measured - zero)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val radius = width * BUBBLE_SHARE
        val tilt = measured - zero
        val perDegree = width / 2f / FULL_DEG
        val x = (width / 2f - tilt.right * perDegree).coerceIn(radius, width - radius)
        val y = (height / 2f - tilt.near * perDegree).coerceIn(radius, height - radius)
        canvas.drawCircle(width / 2f, height / 2f, radius * 1.2f, ring)
        canvas.drawCircle(x, y, radius, bubble)
    }

    private companion object {
        /** The lean that takes the bubble to the edge. */
        const val FULL_DEG = 30f
        const val BUBBLE_SHARE = 0.14f
    }
}
