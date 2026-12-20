package jp.smdlab.puckphone.host

import android.content.Context
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.Hand
import androidx.xr.arcore.HandJointType
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Aligning by finger: each round, the user first holds the puck to a frame shown in the air ([AlignFrame], as for a
 * passport photo), then touches the film's numbered targets with the index fingertip, which the glasses'
 * hand tracking places where it looks right, and the puck screen's placement is corrected to match
 * ([PuckFollower.correction], kept across runs). Drives [FingerTouch] every frame and shows [TouchGuideView.Guide]s.
 * On the main thread.
 */
class FingerAlign(
    private val activity: ComponentActivity,
    private val follower: PuckFollower,
    private val show: (TouchGuideView.Guide?) -> Unit,
    private val log: (String) -> Unit,
) {
    private val targetsMm = PuckFilm.TOUCH_POINT_IDS.map { checkNotNull(PuckFilm.centre(it)) { "touch point $it is on no film" } }
    private var touch: FingerTouch? = null
    private var session: Session? = null
    private val handJobs = ArrayList<Job>()
    /** Each hand's index fingertip in the world (perception space), while tracked. */
    private val tips = listOf(AtomicReference<DoubleArray?>(null), AtomicReference<DoubleArray?>(null))
    private var lastLogMs = 0L
    /** All touches taken and the fit done: the guide stays up a moment, nothing more is taken. */
    private var finished = false
    /** The guide last shown: an unchanged one is not drawn again. */
    private var shown: TouchGuideView.Guide? = null
    private var frame: AlignFrame? = null
    /** The puck was held to this round's frame: its targets can be touched. */
    private var placed = false
    /** Since when the puck has lain on the frame without a break; null while it does not. */
    private var onFrameSinceMs: Long? = null

    val isRunning: Boolean
        get() = touch != null

    /** Starts over from the first target; false (and says why) when it cannot. */
    fun start(s: Session): Boolean {
        if (touch != null) return true
        if (!follower.isRunning) {
            log("指で合わせる：パックの追跡が止まっている（Follow puck を押す）")
            return false
        }
        if (activity.checkSelfPermission(HAND_TRACKING) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            log("指で合わせる：手の追跡の許可が無い（adb shell pm grant jp.smdlab.puckphone.host $HAND_TRACKING）")
            return false
        }
        val configured = runCatching { s.configure(s.config.copy(handTracking = HandTrackingMode.BOTH)) }
            .getOrElse { e -> log("指で合わせる：手の追跡を設定できない: $e"); return false }
        if (configured !is SessionConfigureSuccess) {
            log("指で合わせる：手の追跡を設定できない: $configured")
            return false
        }
        session = s
        listOf(Hand.left(s), Hand.right(s)).forEachIndexed { i, hand -> if (hand != null) handJobs += followTip(hand, tips[i]) }
        if (handJobs.isEmpty()) {
            log("指で合わせる：手の追跡が無い")
            stop()
            return false
        }
        finished = false
        placed = false
        onFrameSinceMs = null
        touch = FingerTouch(targetsMm.map { (x, y) -> doubleArrayOf(x / MM_PER_M, y / MM_PER_M, 0.0) }, rounds = ROUNDS)
        frame = runCatching { AlignFrame(activity, s) }.getOrElse { e -> log("指で合わせる：枠を出せない: $e"); null }
        log("指で合わせる：パックを $ROUNDS か所に置き、それぞれで印 1〜5 を順に人差し指の爪の先で触る（いまの補正 ${describe(follower.correction)}）")
        return true
    }

    fun stop() {
        handJobs.forEach { it.cancel() }
        handJobs.clear()
        tips.forEach { it.set(null) }
        session?.let { s -> runCatching { s.configure(s.config.copy(handTracking = HandTrackingMode.DISABLED)) } }
        session = null
        if (touch != null && !finished) log("指で合わせる：やめた")
        touch = null
        finished = false
        shown = null
        frame?.close()
        frame = null
        show(null)
    }

    private fun followTip(hand: Hand, into: AtomicReference<DoubleArray?>): Job = activity.lifecycleScope.launch {
        try {
            hand.state.collect { state ->
                val pose = if (state.trackingState == TrackingState.TRACKING) state.handJoints[HandJointType.INDEX_TIP] else null
                val t = pose?.translation
                into.set(t?.let { doubleArrayOf(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }?.takeIf { p -> p.all { it.isFinite() } })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("指で合わせる：手の追跡が止まった: $e")
            into.set(null)
        }
    }

    /** Every frame while running. */
    fun onFrame() {
        val t = touch ?: return
        if (finished) return
        val now = SystemClock.uptimeMillis()
        if (!placed) return holdToFrame(t, now)
        // Only a puck seen just now: the finger is put in the axes of the head the camera frame was placed with
        val onPuck = follower.latest()?.takeIf { now - it.uptimeMs <= SAMPLE_FRESH_MS }
        if (onPuck == null) {
            guide(t, 0f, "パックが見えない：フィルムをカメラに向ける")
            return
        }
        val worldToHead = onPuck.headToWorld.inverse()
        val fingertips = tips.mapNotNull { it.get()?.let(worldToHead::apply) }
        when (val step = t.sample(now, onPuck.faceToHead, follower.correction, fingertips)) {
            is FingerTouch.Step.Waiting -> {
                val note = step.distanceM?.let { "指先から印まで %.0f mm".format(it * MM_PER_M) } ?: "指が見えない：手をグラスの前に"
                guide(t, step.held, note)
                if (now - lastLogMs >= LOG_EVERY_MS) {
                    lastLogMs = now
                    log("指で合わせる：印 ${step.target + 1} を待つ（$note）")
                }
            }
            is FingerTouch.Step.Took -> {
                val o = step.offsetM
                val roundTaken = (t.taken - 1) / targetsMm.size + 1
                log("指で合わせる：$roundTaken/$ROUNDS か所目、印 ${step.target + 1} を取った。ずれ %.1f mm（頭の軸で x %.1f, y %.1f, z %.1f mm）"
                    .format(norm(o) * MM_PER_M, o[0] * MM_PER_M, o[1] * MM_PER_M, o[2] * MM_PER_M))
                when {
                    t.isDone -> finish(t)
                    t.next == 0 -> {
                        // The next round starts by holding the puck to its frame
                        placed = false
                        onFrameSinceMs = null
                        guide(t, 0f, "次は：${PLACES[t.round].label}")
                    }
                    else -> guide(t, 0f, "印 ${step.target + 1} を取った")
                }
            }
            FingerTouch.Step.Done -> finish(t)
        }
    }

    /**
     * Before a round's touches: the frame stands where the puck should be, before the eyes (it moves with the head),
     * and the round starts once the tracked puck has lain on it for [ON_FRAME_MS].
     */
    private fun holdToFrame(t: FingerTouch, now: Long) {
        val place = PLACES[t.round]
        val head = follower.headNow()
        if (head == null) {
            frame?.hide()
            guide(t, 0f, "頭の位置が取れていない", placing = true)
            return
        }
        val wanted = place.panelToHead()
        // Shown a little toward the eyes, so it is not drawn in the same plane as the puck screen on the puck
        frame?.let { f -> f.show(head * wanted * FRAME_IN_FRONT, matched = isOnFrame(now, wanted)) }
        val onPuck = follower.latest()?.takeIf { now - it.uptimeMs <= SAMPLE_FRESH_MS }
        // Compared in the head's axes: the frame moves with the head, and the camera frame had its own head pose
        val diff = onPuck?.panelToHead?.differenceTo(wanted)
        if (diff == null || diff[0] > FRAME_NEAR_M || diff[1] > FRAME_NEAR_DEG) {
            onFrameSinceMs = null
            val note = diff?.let {
                "枠まで %.0f mm、%.0f°（合わないときは Clear align で前の補正を消す）"
                    .format(roundTo(it[0] * MM_PER_M, NOTE_MM_STEP), roundTo(it[1], NOTE_DEG_STEP))
            } ?: "パックが見えない：フィルムをカメラに向ける"
            guide(t, 0f, note, placing = true)
            return
        }
        val since = onFrameSinceMs ?: now.also { onFrameSinceMs = it }
        if (now - since < ON_FRAME_MS) {
            guide(t, 0f, "枠に合っている。そのまま", placing = true)
            return
        }
        placed = true
        frame?.hide()
        log("指で合わせる：${t.round + 1}/$ROUNDS か所目の枠に合った（${place.label}）。印を触る")
        guide(t, 0f, "パックをそのまま止めて、印を触る")
    }

    /** The puck seen just now lies on the frame at [wanted] (in the head's axes). */
    private fun isOnFrame(now: Long, wanted: Rigid): Boolean {
        val onPuck = follower.latest()?.takeIf { now - it.uptimeMs <= SAMPLE_FRESH_MS } ?: return false
        val diff = onPuck.panelToHead.differenceTo(wanted)
        return diff[0] <= FRAME_NEAR_M && diff[1] <= FRAME_NEAR_DEG
    }

    /** Shows the guide when it changed (the hold in steps, so not every frame). */
    private fun guide(t: FingerTouch, held: Float, note: String, placing: Boolean = false) {
        val round = t.round.coerceAtMost(ROUNDS - 1)
        val next = if (t.isDone) targetsMm.size else t.next
        val steps = (held * HOLD_STEPS).toInt().toFloat() / HOLD_STEPS
        val g = TouchGuideView.Guide(targetsMm, next, steps, note, round, ROUNDS, PLACES[round], placing)
        if (g == shown) return
        shown = g
        show(g)
    }

    private fun finish(t: FingerTouch) {
        if (finished) return
        finished = true
        val fit = t.fit()
        when {
            fit == null -> log("指で合わせる：印が一直線に並んでいて補正を決められない。やり直す")
            fit.rmsM > MAX_RMS_M -> log("指で合わせる：印どうしが合わない（残りのずれ %.1f mm）。補正しない。やり直す".format(fit.rmsM * MM_PER_M))
            !isSmall(fit.rigid) -> log("指で合わせる：補正が大きすぎる（${describe(fit.rigid)}）。補正しない。やり直す")
            else -> {
                follower.correction = fit.rigid
                save(activity, fit.rigid)
                log("指で合わせる：補正した（${describe(fit.rigid)}、残りのずれ %.1f mm）。保存した".format(fit.rmsM * MM_PER_M))
            }
        }
        guide(t, 0f, "おわり")
        // Leaves the guide up a moment, then the puck screen is the app's again
        activity.lifecycleScope.launch {
            delay(DONE_SHOWN_MS)
            if (touch === t) stop()
        }
    }

    companion object {
        const val HAND_TRACKING = "android.permission.HAND_TRACKING"
        private const val MM_PER_M = 1000.0
        private const val LOG_EVERY_MS = 2000L
        private const val DONE_SHOWN_MS = 2500L
        /** A camera frame older than this is not paired with the finger (the head may have moved since). */
        private const val SAMPLE_FRESH_MS = 100L
        /** The puck lies on the frame when this close, for this long. */
        private const val FRAME_NEAR_M = 0.025
        private const val FRAME_NEAR_DEG = 12.0
        private const val ON_FRAME_MS = 500L
        /** The frame is drawn this far toward the eyes from where the puck screen should be. */
        private val FRAME_IN_FRONT = Rigid(Rigid.IDENTITY.rotation, doubleArrayOf(0.0, 0.0, 0.005))
        /** The distance to the frame is shown in steps, so the guide is not redrawn for every millimetre. */
        private const val NOTE_MM_STEP = 5.0
        private const val NOTE_DEG_STEP = 3.0
        /** The hold's ring grows in this many steps. */
        private const val HOLD_STEPS = 20
        /** Where and how to hold the puck each round: different distances, sides and tilts, so a turn is told from a shift. */
        private val PLACES = listOf(
            PuckPlace("1：正面、40 cm、まっすぐ", across = 0f, distanceM = 0.40f, yawDeg = 0f, pitchDeg = 0f),
            PuckPlace("2：少し左、30 cm、右の辺を奥へ 25°", across = -0.6f, distanceM = 0.30f, yawDeg = 25f, pitchDeg = 0f),
            PuckPlace("3：少し右、50 cm、上を奥へ 25°", across = 0.6f, distanceM = 0.50f, yawDeg = 0f, pitchDeg = 25f),
        )
        private val ROUNDS = PLACES.size
        /** The points should agree to within this after the correction, or the touches were off. */
        private const val MAX_RMS_M = 0.006
        /** A correction beyond these is not a calibration's error but a mistake. */
        private const val MAX_SHIFT_M = 0.05
        private const val MAX_TURN_DEG = 10.0
        private const val PREFS = "finger_align"
        private const val KEY = "correction"

        /** The correction saved by the last alignment, or null. */
        fun load(context: Context): Rigid? {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return null
            val values = saved.split(',').mapNotNull { it.toDoubleOrNull() }
            return Rigid.fromRows(values)?.takeIf(::isSmall)
        }

        fun save(context: Context, correction: Rigid?) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
                if (correction == null) remove(KEY) else putString(KEY, correction.rows().joinToString(","))
            }.apply()
        }

        fun turnDeg(r: Rigid): Double {
            val trace = r.rotation[0] + r.rotation[4] + r.rotation[8]
            return Math.toDegrees(acos(((trace - 1) / 2).coerceIn(-1.0, 1.0)))
        }

        fun isSmall(r: Rigid): Boolean = norm(r.translation) <= MAX_SHIFT_M && turnDeg(r) <= MAX_TURN_DEG

        fun describe(r: Rigid): String = "%.1f mm、%.2f°".format(norm(r.translation) * MM_PER_M, turnDeg(r))

        private fun roundTo(value: Double, step: Double): Double = kotlin.math.round(value / step) * step

        private fun norm(v: DoubleArray): Double = sqrt(v.sumOf { it * it })
    }
}
