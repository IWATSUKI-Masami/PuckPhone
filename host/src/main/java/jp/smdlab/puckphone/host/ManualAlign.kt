package jp.smdlab.puckphone.host

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

/**
 * Aligning by hand: buttons that move the puck screen a little at a time (up and down, left and right, nearer and
 * farther) until it lies on the puck, best with the puck lying still on a desk; Save keeps the shift as part of where
 * the camera is on the head, as aligning by finger does, and [onSaved] restarts the tracking with it. On the main
 * thread.
 */
class ManualAlign(
    private val context: Context,
    private val follower: PuckFollower,
    /** Whether aligning by finger runs: no shifting then (its fit takes the puck as the calibration alone places it). */
    private val isFingerAligning: () -> Boolean,
    private val log: (String) -> Unit,
    /** A new calibration was saved: the tracking is to read it again. */
    private val onSaved: () -> Unit,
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
        add("Save shift") { save() }
        add("Undo shift") { follower.clearNudge(); log("手で合わせる：ずらしを 0 に戻した") }
    }

    /** Moves the puck screen one step: [right], [up], [near] are -1, 0 or +1. */
    private fun nudge(right: Int, up: Int, near: Int = 0) {
        if (!follower.isRunning || follower.calibration == null) return log("手で合わせる：追跡が動いていない（Follow puck）")
        if (isFingerAligning()) return log("手で合わせる：指で合わせているあいだはできない")
        follower.nudgeBy(doubleArrayOf(right * STEP_M, up * STEP_M, near * STEP_M))
        log("手で合わせる：ずらし ${describe(follower.nudgeM)}（Save shift で保存）")
    }

    /** Keeps the shift as where the camera is on the head, for this lens, and starts the tracking again with it. */
    private fun save() {
        val c = follower.calibration ?: return log("手で合わせる：追跡がまだ始まっていない")
        val n = follower.nudgeM
        if (n.all { it == 0.0 }) return log("手で合わせる：ずらしが 0 なので保存しない")
        val t = c.cameraToHead.translation
        val camera = Rigid(c.cameraToHead.rotation, DoubleArray(3) { t[it] + n[it] })
        if (!FingerAlign.isBelievable(camera)) {
            return log("手で合わせる：ずらしが大きすぎるので保存しない（${describe(n)}。Undo shift で戻す）")
        }
        FingerAlign.saveFit(context, c.isGenericStart, FingerAlign.Companion.SavedFit(camera, c.focalScale, c.baseFx))
        follower.clearNudge()
        log("手で合わせる：保存した（${describe(n)} ずらした。カメラ：${FingerAlign.describeCamera(camera)}）")
        onSaved()
    }

    private fun describe(n: DoubleArray): String =
        "右 %+.0f mm、上 %+.0f mm、手前 %+.0f mm".format(n[0] * MM_PER_M, n[1] * MM_PER_M, n[2] * MM_PER_M)

    companion object {
        /** One press moves the puck screen this far. */
        const val STEP_M = 0.002
        private const val MM_PER_M = 1000.0
    }
}
