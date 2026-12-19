package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.InputDevice
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout

/**
 * The phone screen shown on the puck: a SurfaceView that hosts a PuckPhone app's UI, with the
 * trackpad's fingers drawn on top. Under pointer capture the trackpad's absolute touches are
 * mapped 1:1 onto this screen and forwarded to the app.
 */
class PhoneScreenView(
    context: Context,
    private val widthPx: Int,
    private val heightPx: Int,
    private val appLink: PhoneAppConnection,
    private val log: (String) -> Unit,
) : FrameLayout(context) {

    private val surface = SurfaceView(context)
    private val fingers = FingerOverlay(context)
    private var loggedEvents = 0

    init {
        setBackgroundColor(Color.argb(255, 40, 40, 48))
        addView(surface, LayoutParams(widthPx, heightPx))
        addView(fingers, LayoutParams(widthPx, heightPx))
        isFocusable = true
        isFocusableInTouchMode = true
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = appLink.attach(PuckPhoneProtocol.ROLE_PUCK, surface)
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) = appLink.detach(PuckPhoneProtocol.ROLE_PUCK)
        })
        setOnCapturedPointerListener { _, event -> onTrackpad(event) }
    }

    fun startCapture() {
        requestFocus()
        log("phone: hasWindowFocus=${hasWindowFocus()} → requestPointerCapture")
        requestPointerCapture()
    }

    fun stopCapture() = releasePointerCapture()

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        log("phone: pointer capture = $hasCapture")
    }

    /** Also used by the activity when the capture is taken by its own window. */
    fun onTrackpad(event: MotionEvent): Boolean {
        val xRange = event.device?.getMotionRange(MotionEvent.AXIS_X, event.source)
        val yRange = event.device?.getMotionRange(MotionEvent.AXIS_Y, event.source)
        if (loggedEvents < LOG_EVENTS || event.actionMasked != MotionEvent.ACTION_MOVE) {
            loggedEvents++
            log(
                "pad ${MotionEvent.actionToString(event.action)} src=0x${Integer.toHexString(event.source)} " +
                    "n=${event.pointerCount} x=${event.x.toInt()} y=${event.y.toInt()} " +
                    "range=${xRange?.max?.toInt()}x${yRange?.max?.toInt()}",
            )
        }
        val sx = widthPx / (xRange?.max ?: DEFAULT_PAD_X)
        val sy = heightPx / (yRange?.max ?: DEFAULT_PAD_Y)
        fingers.show(event, sx, sy)
        val forwarded = MotionEvent.obtain(event).apply {
            transform(Matrix().apply { setScale(sx, sy) })
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        appLink.sendTouch(forwarded)
        forwarded.recycle()
        return true
    }

    private class FingerOverlay(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(160, 255, 200, 0) }
        private var points: List<Pair<Float, Float>> = emptyList()

        fun show(event: MotionEvent, sx: Float, sy: Float) {
            val lifting = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
            points = if (lifting) emptyList() else (0 until event.pointerCount).map { i ->
                event.getX(i) * sx to event.getY(i) * sy
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            points.forEach { (x, y) -> canvas.drawCircle(x, y, RADIUS, paint) }
        }

        private companion object {
            const val RADIUS = 36f
        }
    }

    private companion object {
        const val LOG_EVENTS = 12
        const val DEFAULT_PAD_X = 1440f
        const val DEFAULT_PAD_Y = 2880f
    }
}
