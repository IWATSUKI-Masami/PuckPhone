package jp.smdlab.puckphone.host

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

/**
 * Aligning by hand: buttons that move the puck screen a little at a time (up and down, left and right, nearer and
 * farther) until it lies on the puck, best with the puck lying still on a desk. Each press is saved at once as part
 * of where the camera is on the head (as aligning by finger saves it), so the shift outlasts a restart; the tracking
 * goes on meanwhile with the shift added, and reads the saved value at its next start. On the main thread.
 */
class ManualAlign(
    private val context: Context,
    private val follower: PuckFollower,
    /** Whether aligning by finger runs: no shifting then (its fit takes the puck as the calibration alone places it). */
    private val isFingerAligning: () -> Boolean,
    private val log: (String) -> Unit,
) {
    /** The row of buttons, for the main window. */
    fun buttons(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        fun add(label: String, onClick: () -> Unit) = addView(Button(context).apply {
            text = label
            setOnClickListener { onClick() }
        })
        add("↑") { nudge(0, +1) }
        add("↓") { nudge(0, -1) }
        add("←") { nudge(-1, 0) }
        add("→") { nudge(+1, 0) }
        add("近") { nudge(0, 0, +1) }
        add("遠") { nudge(0, 0, -1) }
        add("Undo shift") { undo() }
    }

    /** Moves the puck screen one step: [right], [up], [near] are -1, 0 or +1. */
    private fun nudge(right: Int, up: Int, near: Int = 0) {
        if (follower.film == PuckFollower.Film.PATTERN) return log(NOT_FOR_PATTERN)
        if (!follower.isRunning || follower.calibration == null) return log("手で合わせる：追跡が動いていない（Follow puck）")
        if (isFingerAligning()) return log("手で合わせる：指で合わせているあいだはできない")
        val before = follower.nudgeM
        follower.nudgeBy(doubleArrayOf(right * STEP_M, up * STEP_M, near * STEP_M))
        if (!save()) {
            follower.clearNudge()
            follower.nudgeBy(before)
        }
    }

    /** Back to the camera position the tracking started with (the shifts since are dropped, and saved so). */
    private fun undo() {
        if (follower.film == PuckFollower.Film.PATTERN) return log(NOT_FOR_PATTERN)
        follower.clearNudge()
        save()
        log("手で合わせる：ずらしを 0 に戻した")
    }

    /** Saves the camera on the head with the shift now; false (and says why) when that is no believable place. */
    private fun save(): Boolean {
        val c = follower.calibration ?: return false
        val n = follower.nudgeM
        val t = c.cameraToHead.translation
        val camera = Rigid(c.cameraToHead.rotation, DoubleArray(3) { t[it] + n[it] })
        if (!FingerAlign.isBelievable(camera)) {
            log("手で合わせる：これ以上ずらせない（${describe(n)}）")
            return false
        }
        FingerAlign.saveFit(context, c.isGenericStart, FingerAlign.Companion.SavedFit(camera, c.focalScale, c.baseFx))
        log("手で合わせる：ずらし ${describe(n)}（保存した）")
        return true
    }

    private fun describe(n: DoubleArray): String =
        "右 %+.0f mm、上 %+.0f mm、手前 %+.0f mm".format(n[0] * MM_PER_M, n[1] * MM_PER_M, n[2] * MM_PER_M)

    companion object {
        const val NOT_FOR_PATTERN = "手で合わせる：絵柄のフィルムでは要らない（ArUco のフィルムなら Film ボタンで切り替える）"
        /** One press moves the puck screen this far. */
        const val STEP_M = 0.002
        private const val MM_PER_M = 1000.0
    }
}
