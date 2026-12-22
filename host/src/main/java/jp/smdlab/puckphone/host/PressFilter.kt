package jp.smdlab.puckphone.host

/**
 * Which presses seen while the fingertip is over the puck's face go to the app. One press of the finger may be seen
 * up to three times: as the pad's click, as the system's touch of the hand on the panel, and as the fingertip coming
 * down ([FingerCursor.Press]). The pad's click is the sure one. Plain Kotlin; places in the puck screen's pixels,
 * times in ms.
 */
class PressFilter {

    enum class By { PAD, HAND, FINGERTIP }

    private var last: By? = null
    private var lastMs = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var lastPadMs: Long? = null
    /** The system's touch of the hand taken as a press, whose fingertip has not been seen coming down yet. */
    private var handTouch: HandTouch? = null

    private data class HandTouch(val x: Float, val y: Float, val liftedMs: Long? = null)

    /**
     * True when the press is a new one, which is then noted as the last.
     *
     * @param padReaches the pad's pointer is where its clicks reach this app; what the hand tracking sees is then left
     *   to the pad while the user is clicking it (the fingertip's height is a few mm off, and would type a key passed
     *   over), unless it is a slide the pad does not make ([isSlide])
     */
    fun accept(by: By, t: Long, x: Float, y: Float, padReaches: Boolean = false, isSlide: Boolean = false): Boolean {
        val clickedAt = lastPadMs
        if (by == By.PAD) lastPadMs = t
        val isOfHandTouch = by == By.FINGERTIP && !isSlide && takeHandTouch(t, x, y)
        if (by == By.HAND) handTouch = null
        if (isSeenAgain(by, t, x, y)) {
            // The touch has had its click: the next click is another press
            if (by == By.PAD) last = By.PAD
            return false
        }
        if (isOfHandTouch) return false
        if (by != By.PAD && !isSlide && padReaches && clickedAt != null && t - clickedAt < PAD_TRUSTED_MS) return false
        last = by
        lastMs = t
        lastX = x
        lastY = y
        // Any other press taken means the finger has left the touch's place
        handTouch = if (by == By.HAND) HandTouch(x, y) else null
        return true
    }

    /** The last press came to nothing (its slide was taken away): the next is a new one. */
    fun forgetLast() {
        last = null
    }

    /** The system's touch of the hand has lifted; the fingertip's press may still come, a little late. */
    fun handLifted(t: Long) {
        handTouch = handTouch?.let { if (it.liftedMs == null) it.copy(liftedMs = t) else it }
    }

    /**
     * True when the fingertip's press is that of the system's touch, however long the finger has been resting there.
     * A touch has one such press: the next one is taken for the finger pressing again, even if the lift was never seen.
     */
    private fun takeHandTouch(t: Long, x: Float, y: Float): Boolean {
        val touch = handTouch ?: return false
        val isOver = touch.liftedMs != null && t - touch.liftedMs >= LATE_FINGERTIP_MS
        if (!isOver && !isSamePlace(x - touch.x, y - touch.y)) return false
        handTouch = null
        return !isOver
    }

    private fun isSamePlace(dx: Float, dy: Float) = kotlin.math.hypot(dx, dy) < SAME_PLACE_PX

    /** Two clicks of the pad are always two presses; otherwise a press soon after the last, near it, is the same one. */
    private fun isSeenAgain(by: By, t: Long, x: Float, y: Float): Boolean {
        if (last == null || (by == By.PAD && last == By.PAD)) return false
        val within = if (by == By.PAD) CLICK_AFTER_TOUCH_MS else ONE_PRESS_MS
        return t - lastMs < within && isSamePlace(x - lastX, y - lastY)
    }

    companion object {
        /** The pad's click and the finger seen touching come this close for one press (the hand tracking lags). */
        const val ONE_PRESS_MS = 600L
        /** A finger laid on a key (and seen as a tap) clicks it within this. */
        const val CLICK_AFTER_TOUCH_MS = 1200L
        /** The fingertip's tap is decided about 250 ms after it comes down, so it may follow the touch's lift by this. */
        const val LATE_FINGERTIP_MS = 300L
        /** About 9 mm on the face: farther apart, two presses are two keys typed quickly. */
        const val SAME_PLACE_PX = 80f
        /** The user is pressing the pad to click while its last click is newer than this. */
        const val PAD_TRUSTED_MS = 3000L
    }
}
