package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol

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
    private val guide = TouchGuideView(context, detailed = false)
    /** While aligning by finger: the guide covers the screen and the trackpad's touches go to [onGuideFelt], not the app. */
    private var guiding = false
    /**
     * While aligning by finger: the pad felt the finger on the film at the event's time (uptime): any touch or hover
     * event, which the pad sends only while something is on it (a nail is felt only now and then).
     */
    var onGuideFelt: ((Long) -> Unit)? = null
    private var loggedEvents = 0
    private var loggedPointer = 0
    /** The system pointer's own press, passed on event by event. */
    private var pointerDown = false
    /** A finger is down on the app's screen, by the pointer, a tap or a slide. */
    private val pressing: Boolean
        get() = pointerDown || tapLift != null || slideDownTime != 0L
    private val presses = PressFilter()
    /** The pad's pointer is over one of this app's windows, so its clicks come here. */
    private var padReaches = false
    private var swipe: Swipe? = null
    /**
     * Without [fingerCursor], the puck screen's cursor (the yellow dot) is the system pointer moved by this much:
     * two-finger swipes move the cursor but not the pointer, and the cursor keeps where they left it. Back to 0 when
     * the pointer leaves the screen.
     */
    private var offsetX = 0f
    private var offsetY = 0f
    private var loggedScrolls = 0

    init {
        setBackgroundColor(EMPTY_SCREEN)
        addView(surface, LayoutParams(widthPx, heightPx))
        addView(guide, LayoutParams(widthPx, heightPx))
        // Over the guide too: where the pad puts the pointer shows while the targets are touched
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
     * No system arrow over the puck screen: the pad moves it by far more than the finger slides, while the cursor
     * (the yellow ring) is where the finger is.
     */
    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon =
        PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)

    /**
     * The system pointer (or a hand) pressing on the panel, in this view's pixels. A mouse-like press counts only
     * with its primary button; it goes to the app as one finger on a touchscreen, at the cursor.
     */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        logPointer("touch", event)
        val isLift = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (isLift && !isPadFinger(event)) presses.handLifted(SystemClock.uptimeMillis())
        if (guiding) return guideFelt(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            endSwipe() // a click during a swipe's last scrolls: the swipe's finger lifts first
            pointerDown = false
            if (isPadFinger(event)) padReaches = true
            if (!isPrimaryPress(event)) return true
            // With the finger seen, the pad's click is a quick tap where the finger is: pressing the pad moves the
            // finger (and the cursor) and takes a while, which the apps would take for a drag or a long press
            val isPad = isPadFinger(event)
            val cursor = if (isPad) recentCursor() else fingerCursor
            if (cursor != null) {
                if (isPad) padTap(cursor) else handTap(event, cursor)
                return true
            }
            if (slideDownTime != 0L) return true
            liftTap()
            val by = if (isPad) PressFilter.By.PAD else PressFilter.By.HAND
            if (!presses.accept(by, SystemClock.uptimeMillis(), cursorX(event.x), cursorY(event.y), padReaches)) return true
            pointerDown = true
        }
        if (!pointerDown) return true
        if (isLift) pointerDown = false
        val forwarded = asFinger(event)
        logPress("click", event.actionMasked, forwarded.x, forwarded.y)
        showFinger(forwarded.x, forwarded.y, pressed = !isLift)
        appLink.sendTouch(forwarded)
        forwarded.recycle()
        return true
    }

    private fun isPrimaryPress(event: MotionEvent): Boolean =
        event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE || event.isButtonPressed(MotionEvent.BUTTON_PRIMARY)

    /** The first pointer of [event] as a finger on a touchscreen at the cursor, without the mouse's buttons. */
    private fun asFinger(event: MotionEvent): MotionEvent {
        val coords = MotionEvent.PointerCoords().also { event.getPointerCoords(0, it) }
        val (x, y) = pressPosition(event)
        coords.x = x
        coords.y = y
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) pressAt = null
        return finger(event.downTime, event.eventTime, event.actionMasked, coords, event.metaState)
    }

    /**
     * Where the hand tracking sees the fingertip over the puck's face, in this view's pixels; null when it sees none
     * near. While set it is the cursor: the pad's clicks become [fingerTap]s and swipes start there, wherever the
     * pad's pointer is.
     */
    var fingerCursor: Pair<Float, Float>? = null
        set(value) {
            if (value == field) return
            if (field != null) {
                lastCursor = field
                lastCursorMs = SystemClock.uptimeMillis()
            }
            field = value
            if (!guiding && swipe == null && !pressing) showFinger(value?.first, value?.second)
        }

    private var lastCursor: Pair<Float, Float>? = null
    private var lastCursorMs = 0L

    /** Where the finger is, or was until a moment ago: a pressing finger is often hidden by the hand just then. */
    private fun recentCursor(): Pair<Float, Float>? =
        fingerCursor ?: lastCursor?.takeIf { SystemClock.uptimeMillis() - lastCursorMs < CURSOR_RECENT_MS }

    /** The finger shown at x, y (none if null) the way the app asks: the ring, its own, or not at all. */
    private fun showFinger(x: Float?, y: Float?, pressed: Boolean = false) {
        val isRing = appLink.pointer != PuckPhoneProtocol.POINTER_NONE && appLink.pointer != PuckPhoneProtocol.POINTER_HOVER
        // The aligning guide shows where the finger is whatever the app
        if (isRing || guiding) fingers.showAt(x, y, pressed) else fingers.showAt(null, null)
        if (appLink.pointer == PuckPhoneProtocol.POINTER_HOVER && !guiding && !pressed) sendHover(x, y)
    }

    private var hoverSent = false

    private fun sendHover(x: Float?, y: Float?) {
        val isOver = x != null && y != null
        if (!isOver && !hoverSent) return
        hoverSent = isOver
        val now = SystemClock.uptimeMillis()
        val coords = MotionEvent.PointerCoords().apply { this.x = x ?: 0f; this.y = y ?: 0f }
        val event = finger(now, now, if (isOver) MotionEvent.ACTION_HOVER_MOVE else MotionEvent.ACTION_HOVER_EXIT, coords)
        appLink.sendTouch(event)
        event.recycle()
    }

    /** The fingertip's height over the film now, for the log: a click of the pad shows how a touching finger reads. */
    var fingerAboveMm: Double? = null

    /** The pad's click while the finger is seen: a tap at the finger, the surest press there is. */
    private fun padTap(at: Pair<Float, Float>) {
        log("パッドのクリック：指の高さ ${fingerAboveMm?.let { "%.1f mm".format(it) } ?: "不明"}")
        if (slideDownTime != 0L) {
            // Just begun, a slide is this same touch; a keyboard's click is a key, and an old slide was no slide
            val isSameTouch = SystemClock.uptimeMillis() - slideDownTime < PressFilter.ONE_PRESS_MS
            if (isSameTouch && appLink.pointer != PuckPhoneProtocol.POINTER_HOVER) return
            cancelSlide()
            presses.forgetLast()
        }
        liftTap()
        fingerTap(PressFilter.By.PAD, at)
    }

    /**
     * The system's touch of a hand on the panel while the finger is seen: the fingertip's own comes where the cursor
     * is; elsewhere it is a ray of the hand holding the puck, and no press.
     */
    private fun handTap(event: MotionEvent, cursor: Pair<Float, Float>) {
        if (slideDownTime != 0L) return
        val isFingertip = kotlin.math.hypot(event.x - cursor.first, event.y - cursor.second) < PressFilter.SAME_PLACE_PX
        if (isFingertip) fingerTap(by = PressFilter.By.HAND)
    }

    /**
     * The fingertip pressing on the film: a quick tap at [fingerCursor]. The hand tracking sees the finger come down
     * and up only some time apart (a second or more), which the apps would take for a long press, so the tap is sent
     * whole as the finger comes down and its lifting is not waited for.
     */
    private fun fingerTap(by: PressFilter.By, at: Pair<Float, Float>? = fingerCursor) {
        val (x, y) = at ?: return
        val down = SystemClock.uptimeMillis()
        if (guiding || pressing) return
        if (!presses.accept(by, down, x, y, padReaches)) return log("押下を送らない：$by は直前と同じ操作 at ${x.toInt()},${y.toInt()}")
        endSwipe()
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        sendFinger(down, down, MotionEvent.ACTION_DOWN, coords)
        showFinger(x, y, pressed = true)
        val lift = Runnable {
            tapLift = null
            sendFinger(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, coords)
            showFinger(fingerCursor?.first, fingerCursor?.second)
        }
        tapLift = lift
        postDelayed(lift, FINGER_TAP_MS)
    }

    private var slideDownTime = 0L

    /** One step of the fingertip's press on the film ([FingerStroke]): a tap, or a slide's finger on the app's screen. */
    fun fingerStroke(out: FingerStroke.Out) {
        if (guiding) return
        val now = SystemClock.uptimeMillis()
        fun coords(x: Float, y: Float) = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        when (out) {
            is FingerStroke.Out.Tap -> fingerTap(PressFilter.By.FINGERTIP, out.x to out.y)
            is FingerStroke.Out.Down -> {
                // On a keyboard a slide only picks a key, which the pad's click does too
                val isSlide = appLink.pointer != PuckPhoneProtocol.POINTER_HOVER
                if (pressing || !presses.accept(PressFilter.By.FINGERTIP, now, out.x, out.y, padReaches, isSlide)) return
                endSwipe()
                slideDownTime = now
                sendFinger(now, now, MotionEvent.ACTION_DOWN, coords(out.x, out.y))
                showFinger(out.x, out.y, pressed = true)
            }
            is FingerStroke.Out.Move -> {
                if (slideDownTime == 0L) return
                sendFinger(slideDownTime, now, MotionEvent.ACTION_MOVE, coords(out.x, out.y))
                showFinger(out.x, out.y, pressed = true)
            }
            is FingerStroke.Out.Up -> {
                if (slideDownTime == 0L) return
                sendFinger(slideDownTime, now, MotionEvent.ACTION_UP, coords(out.x, out.y))
                slideDownTime = 0L
                showFinger(fingerCursor?.first, fingerCursor?.second)
            }
        }
    }

    /** A finger's tap waiting to lift. */
    private var tapLift: Runnable? = null

    /** Lifts a finger's tap now, if one is down. */
    private fun liftTap() {
        val lift = tapLift ?: return
        removeCallbacks(lift)
        lift.run()
    }

    /** Takes a slide's finger away without a lift, if one is down: the app does nothing with it. */
    private fun cancelSlide() {
        if (slideDownTime == 0L) return
        val coords = MotionEvent.PointerCoords().apply { pressure = 1f; size = 1f }
        sendFinger(slideDownTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, coords)
        slideDownTime = 0L
    }

    private fun sendFinger(downTime: Long, eventTime: Long, action: Int, coords: MotionEvent.PointerCoords) {
        val event = finger(downTime, eventTime, action, coords)
        logPress("finger", action, coords.x, coords.y)
        appLink.sendTouch(event)
        event.recycle()
    }

    private fun cursorX(pointerX: Float) = fingerCursor?.first ?: (pointerX + offsetX).coerceIn(0f, widthPx - 1f)
    private fun cursorY(pointerY: Float) = fingerCursor?.second ?: (pointerY + offsetY).coerceIn(0f, heightPx - 1f)

    /**
     * Where a pad's press that began without [fingerCursor] goes: set at its down and kept till its lift; it follows
     * the finger cursor, if one comes, only once that has moved past [DRAG_SLOP_PX] (a drag).
     */
    private var pressAt: Pair<Float, Float>? = null

    private fun pressPosition(event: MotionEvent): Pair<Float, Float> {
        val now = cursorX(event.x) to cursorY(event.y)
        val at = pressAt
        if (event.actionMasked == MotionEvent.ACTION_DOWN || at == null) return now.also { pressAt = it }
        val finger = fingerCursor ?: return at
        val moved = kotlin.math.hypot(finger.first - at.first, finger.second - at.second)
        return if (moved > DRAG_SLOP_PX) finger.also { pressAt = it } else at
    }

    private fun finger(downTime: Long, eventTime: Long, action: Int, coords: MotionEvent.PointerCoords, metaState: Int = 0): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        return MotionEvent.obtain(
            downTime, eventTime, action, 1, arrayOf(properties), arrayOf(coords),
            metaState, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    /**
     * Two fingers sliding on the pad come from AURA as scrolls (no press, the pointer stays): they become one finger
     * dragging from the cursor, so the app sees a swipe. The finger lifts when the scrolls stop for a moment, and the
     * cursor stays where it lifted.
     */
    private fun onScroll(event: MotionEvent) {
        if (pressing) return
        val now = SystemClock.uptimeMillis()
        val h = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
        val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        if (loggedScrolls < LOG_SCROLLS) {
            loggedScrolls++
            log("scroll h=%.2f v=%.2f at %d,%d".format(h, v, event.x.toInt(), event.y.toInt()))
        }
        val swipe = this.swipe ?: Swipe(now, event.x, event.y, cursorX(event.x), cursorY(event.y)).also {
            this.swipe = it
            send(it, MotionEvent.ACTION_DOWN, now)
        }
        // The finger on the screen follows the fingers on the pad (checked on AURA for h: h > 0 is the fingers going left)
        swipe.x = (swipe.x - h * SCROLL_PX).coerceIn(0f, widthPx - 1f)
        swipe.y = (swipe.y + v * SCROLL_PX).coerceIn(0f, heightPx - 1f)
        send(swipe, MotionEvent.ACTION_MOVE, now)
        offsetX = swipe.x - swipe.pointerX
        offsetY = swipe.y - swipe.pointerY
        removeCallbacks(liftSwipe)
        postDelayed(liftSwipe, SWIPE_LIFT_MS)
    }

    private val liftSwipe = Runnable { endSwipe() }

    /** Lifts the swipe's finger (if one is down); the cursor stays where it lifted. */
    private fun endSwipe() {
        removeCallbacks(liftSwipe)
        val ending = swipe ?: return
        swipe = null
        send(ending, MotionEvent.ACTION_UP, SystemClock.uptimeMillis())
    }

    /** Shows the aligning guide over the app and keeps the trackpad from it; null gives the screen back. */
    fun showGuide(g: TouchGuideView.Guide?) {
        // Any press in progress ends here, both ways: the app gets no lift without its press
        if ((g != null) != guiding) {
            resetPointer()
            if (g != null) sendHover(null, null)
            guide.pointer = null
            if (g != null) loggedPointer = 0
        }
        guiding = g != null
        guide.guide = g
    }

    /** While aligning: the pad felt the finger; nothing goes to the app. */
    private fun guideFelt(event: MotionEvent): Boolean {
        if (isPadFinger(event) && event.actionMasked != MotionEvent.ACTION_CANCEL) onGuideFelt?.invoke(event.eventTime)
        return true
    }

    /**
     * A finger on the puck's trackpad: AURA sends it as a mouse (or a touchpad while the pointer is captured). A
     * hand's ray or fingertip on the panel comes as a touchscreen's finger and is not one (device logs, 2026-12-22).
     */
    private fun isPadFinger(event: MotionEvent): Boolean =
        event.isFromSource(InputDevice.SOURCE_TOUCHPAD) ||
            event.isFromSource(InputDevice.SOURCE_MOUSE)

    /** Lifts any finger and puts the cursor back on the pointer: the screen is gone or shows another app. */
    fun resetPointer() {
        liftTap()
        cancelSlide()
        endSwipe()
        pointerDown = false
        presses.handLifted(SystemClock.uptimeMillis())
        offsetX = 0f
        offsetY = 0f
        pressAt = null
        showFinger(fingerCursor?.first, fingerCursor?.second)
    }

    /** The pointer over the panel: the cursor moves with it, keeping its offset. */
    private fun onHover(x: Float, y: Float) {
        if (swipe == null && !pressing && fingerCursor == null) showFinger(cursorX(x), cursorY(y))
    }

    /** Leaving through an edge ends the offset; a click also makes the pointer "leave" (inside), which keeps it. */
    private fun onHoverExit(x: Float, y: Float) {
        if (swipe != null) return
        val atEdge = x <= EDGE_PX || y <= EDGE_PX || x >= widthPx - 1 - EDGE_PX || y >= heightPx - 1 - EDGE_PX
        if (!atEdge || pressing) return
        offsetX = 0f
        offsetY = 0f
        if (fingerCursor == null) showFinger(null, null)
    }

    private fun send(swipe: Swipe, action: Int, time: Long) {
        val coords = MotionEvent.PointerCoords().apply {
            x = swipe.x
            y = swipe.y
            pressure = 1f
            size = 1f
        }
        logPress("swipe", action, swipe.x, swipe.y)
        val event = finger(swipe.downTime, time, action, coords)
        appLink.sendTouch(event)
        event.recycle()
        showFinger(swipe.x, swipe.y, pressed = action != MotionEvent.ACTION_UP)
    }

    /** One swipe: the pointer stays at pointerX/Y while the finger at x/y moves. */
    private class Swipe(val downTime: Long, val pointerX: Float, val pointerY: Float, var x: Float, var y: Float)

    override fun onDetachedFromWindow() {
        resetPointer()
        super.onDetachedFromWindow()
    }

    /** The pointer over the panel without pressing: the cursor is shown, and two-finger slides swipe. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        logPointer("hover", event)
        notePad(event)
        if (guiding) {
            // The pad moves the pointer only while a finger is on it: that is the finger felt too
            val onPad = event.actionMasked == MotionEvent.ACTION_HOVER_ENTER || event.actionMasked == MotionEvent.ACTION_HOVER_MOVE
            if (onPad && isPadFinger(event)) onGuideFelt?.invoke(event.eventTime)
            guide.pointer = if (onPad) event.x to event.y else null
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> onHover(event.x, event.y)
            MotionEvent.ACTION_HOVER_EXIT -> onHoverExit(event.x, event.y)
            MotionEvent.ACTION_SCROLL -> onScroll(event)
            else -> return super.dispatchGenericMotionEvent(event) // the rest stay with the system
        }
        return true
    }

    /** Whether the pad's pointer is over one of this app's windows; a press makes it "leave" and come back. */
    private fun notePad(event: MotionEvent) {
        if (isPadFinger(event)) padReaches = event.actionMasked != MotionEvent.ACTION_HOVER_EXIT
    }

    /** A pad press that reached another window was taken here, from its down: its other events are taken too. */
    private var tookPressElsewhere = false

    /**
     * The pad's scroll or press that reached another of this app's windows (the main window), as the pad's pointer
     * moved there: while the finger cursor is shown it is meant for the puck screen. A scroll swipes from the cursor
     * and a press is a [fingerTap] there (the press's other events are dropped). True when taken (the other window
     * is to ignore it); hovering always stays with that window.
     */
    fun takePadFromElsewhere(event: MotionEvent): Boolean {
        val action = event.actionMasked
        notePad(event)
        if (tookPressElsewhere && event.source and InputDevice.SOURCE_CLASS_POINTER != 0 && action != MotionEvent.ACTION_SCROLL &&
            action != MotionEvent.ACTION_HOVER_MOVE && action != MotionEvent.ACTION_HOVER_ENTER && action != MotionEvent.ACTION_HOVER_EXIT
        ) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) tookPressElsewhere = false
            return true
        }
        val cursor = recentCursor()
        if (cursor == null || guiding || !isPadFinger(event)) return false
        when (action) {
            MotionEvent.ACTION_SCROLL -> {
                logPointer("elsewhere", event)
                // In this view's pixels, at the cursor: the other window's place means nothing here
                val here = MotionEvent.obtain(event).apply { setLocation(cursor.first, cursor.second) }
                onScroll(here)
                here.recycle()
            }
            MotionEvent.ACTION_DOWN -> {
                logPointer("elsewhere", event)
                tookPressElsewhere = true
                if (isPrimaryPress(event)) padTap(cursor)
            }
            else -> return false
        }
        return true
    }

    /** Every finger put down or lifted for the app, to match with what the app did. */
    private fun logPress(kind: String, action: Int, x: Float, y: Float) {
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_UP) return
        log("to app: $kind ${MotionEvent.actionToString(action)} at ${x.toInt()},${y.toInt()}")
    }

    private fun logPointer(kind: String, event: MotionEvent) {
        // A finger put on or lifted from the pad is always logged: where it lands shows how the pad maps to the screen
        val edge = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_EXIT -> true
            else -> false
        }
        if (!edge && loggedPointer >= LOG_POINTER_EVENTS) return
        if (!edge) loggedPointer++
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
        if (guiding) {
            logPointer("captured", event)
            return guideFelt(event)
        }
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
        if (appLink.pointer != PuckPhoneProtocol.POINTER_NONE) fingers.show(event, sx, sy)
        val forwarded = MotionEvent.obtain(event).apply {
            transform(Matrix().apply { setScale(sx, sy) })
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        appLink.sendTouch(forwarded)
        forwarded.recycle()
        return true
    }

    private class FingerOverlay(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 255, 200, 0)
            strokeWidth = RING_PX
        }
        private var points: List<Pair<Float, Float>> = emptyList()

        fun show(event: MotionEvent, sx: Float, sy: Float) {
            paint.style = Paint.Style.FILL
            val lifting = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
            points = if (lifting) emptyList() else (0 until event.pointerCount).map { i ->
                event.getX(i) * sx to event.getY(i) * sy
            }
            invalidate()
        }

        /** One dot at x, y (none if null): full while pressing, a ring while only pointing. */
        fun showAt(x: Float?, y: Float?, pressed: Boolean = false) {
            points = if (x == null || y == null) emptyList() else listOf(x to y)
            paint.style = if (pressed) Paint.Style.FILL else Paint.Style.STROKE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            points.forEach { (x, y) -> canvas.drawCircle(x, y, RADIUS, paint) }
        }

        private companion object {
            const val RADIUS = 36f
            const val RING_PX = 8f
        }
    }

    private companion object {
        const val LOG_EVENTS = 12
        /** Pointer events are many (hover, scroll): only the first ones are logged, to see what AURA sends. */
        const val LOG_POINTER_EVENTS = 60
        /** Finger travel on the puck screen for one scroll step from AURA (to be tuned on the device). */
        const val SCROLL_PX = 40f
        const val LOG_SCROLLS = 40
        /** The pointer leaving within this of the screen's edge has left it (a click "leaves" from inside). */
        const val EDGE_PX = 4f
        /** How long a finger's tap is held on the app's screen (the apps take up to 300 ms as a tap). */
        const val FINGER_TAP_MS = 80L
        /** A click this soon after the finger was last seen is meant for where it was. */
        const val CURSOR_RECENT_MS = 1000L
        /** A press's finger cursor moving farther than this (about 3 mm on the face) makes it a drag. */
        const val DRAG_SLOP_PX = 28f
        /** No scroll for this long: the finger has left the pad. */
        const val SWIPE_LIFT_MS = 120L
        const val DEFAULT_PAD_X = 1440f
        const val DEFAULT_PAD_Y = 2880f
    }
}
