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
 *
 * On AURA the captured trackpad never reaches the app (device test 2026-12-20), so the system pointer
 * is used too: pressing on this panel with it is a touch at that point, and hovering shows where it is.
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
    private var loggedPointer = 0
    private var pressing = false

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

    /**
     * The system pointer (or a hand) pressing on the panel, in this view's pixels. A mouse-like press counts only
     * with its primary button; it goes to the app as one finger on a touchscreen.
     */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        logPointer("touch", event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) pressing = isPrimaryPress(event)
        if (!pressing) return true
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) pressing = false
        fingers.show(event, 1f, 1f)
        val forwarded = asFinger(event)
        appLink.sendTouch(forwarded)
        forwarded.recycle()
        return true
    }

    private fun isPrimaryPress(event: MotionEvent): Boolean =
        event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE || event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)

    /** The first pointer of [event] as a finger on a touchscreen, without the mouse's buttons. */
    private fun asFinger(event: MotionEvent): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coords = MotionEvent.PointerCoords().also { event.getPointerCoords(0, it) }
        return MotionEvent.obtain(
            event.downTime, event.eventTime, event.actionMasked, 1, arrayOf(properties), arrayOf(coords),
            event.metaState, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    /** The pointer moving over the panel without pressing: only shown, so the user sees where a press would land. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        logPointer("hover", event)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> fingers.showAt(event.x, event.y)
            MotionEvent.ACTION_HOVER_EXIT -> fingers.showAt(null, null)
            else -> return super.dispatchGenericMotionEvent(event) // scrolls and the rest stay with the system
        }
        return true
    }

    private fun logPointer(kind: String, event: MotionEvent) {
        if (loggedPointer >= LOG_POINTER_EVENTS) return
        loggedPointer++
        log(
            "pointer $kind ${MotionEvent.actionToString(event.action)} src=0x${Integer.toHexString(event.source)} " +
                "tool=${event.getToolType(0)} x=${event.x.toInt()} y=${event.y.toInt()}",
        )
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

        fun showAt(x: Float?, y: Float?) {
            points = if (x == null || y == null) emptyList() else listOf(x to y)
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
        /** Pointer events are many (hover, scroll): only the first ones are logged, to see what AURA sends. */
        const val LOG_POINTER_EVENTS = 60
        const val DEFAULT_PAD_X = 1440f
        const val DEFAULT_PAD_Y = 2880f
    }
}
