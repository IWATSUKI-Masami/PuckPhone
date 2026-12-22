package jp.smdlab.puckphone.host

/**
 * What one press of the fingertip on the film is, as the hand tracking sees it: a tap, or a slide that drags the
 * app's screen. The tracking sees the finger come down and lift only a second or more apart, so a press that has not
 * moved by [decideMs] is a tap (sent whole, at once), and one that moves [dragPx] before then is a slide: a finger
 * put down where the press began, moved with the fingertip, and lifted when the tracking sees it lift. Plain Kotlin;
 * places in the puck screen's pixels, times in ms.
 */
class FingerStroke(private val dragPx: Float = DRAG_PX, private val decideMs: Long = DECIDE_MS) {

    sealed interface Out {
        data class Tap(val x: Float, val y: Float) : Out
        data class Down(val x: Float, val y: Float) : Out
        data class Move(val x: Float, val y: Float) : Out
        data class Up(val x: Float, val y: Float) : Out
    }

    private enum class State { IDLE, UNDECIDED, SLIDING, DONE }

    private var state = State.IDLE
    private var startT = 0L
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    /** Where the slide's finger was last moved to: no move is sent again for the same place. */
    private var movedX = 0f
    private var movedY = 0f

    val isSliding: Boolean
        get() = state == State.SLIDING

    /** The fingertip came down on the film at ([x], [y]). */
    fun press(t: Long, x: Float, y: Float): List<Out> {
        val lifted = release()
        state = State.UNDECIDED
        startT = t
        startX = x
        startY = y
        lastX = x
        lastY = y
        return lifted
    }

    /** Where the pressing fingertip is now (null: not seen this frame). */
    fun frame(t: Long, x: Float?, y: Float?): List<Out> {
        if (x != null && y != null) {
            lastX = x
            lastY = y
        }
        return when (state) {
            State.UNDECIDED -> when {
                kotlin.math.hypot(lastX - startX, lastY - startY) > dragPx -> {
                    state = State.SLIDING
                    movedX = lastX
                    movedY = lastY
                    listOf(Out.Down(startX, startY), Out.Move(lastX, lastY))
                }
                t - startT >= decideMs -> {
                    state = State.DONE
                    // Where the finger has settled: it was still coming down when the press was first seen
                    listOf(Out.Tap(lastX, lastY))
                }
                else -> emptyList()
            }
            State.SLIDING -> if (x != null && y != null && (x != movedX || y != movedY)) {
                movedX = x
                movedY = y
                listOf(Out.Move(x, y))
            } else emptyList()
            State.IDLE, State.DONE -> emptyList()
        }
    }

    /** The fingertip lifted (or is gone). */
    fun release(): List<Out> {
        val out = when (state) {
            State.UNDECIDED -> listOf(Out.Tap(lastX, lastY))
            State.SLIDING -> listOf(Out.Up(lastX, lastY))
            State.IDLE, State.DONE -> emptyList()
        }
        state = State.IDLE
        return out
    }

    companion object {
        /** About 6 mm on the face: the tracking's shake stays under it. */
        const val DRAG_PX = 56f
        /** A press still this long is a tap. */
        const val DECIDE_MS = 250L
    }
}
