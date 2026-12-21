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
import kotlin.math.sqrt

/**
 * Aligning by finger: each round, the user first holds the puck to a frame shown in the air ([AlignFrame], as for a
 * passport photo), then lays the index fingertip on each of the film's numbered targets and lifts it (the trackpad
 * under the film feels both, [onPadTouch]); the glasses' hand tracking places the fingertip where it looks right. From the
 * touches it finds where the camera is on the head and, when the lens is the model's, how far off its focal length is
 * ([CameraFit]); both are kept across runs ([withSavedFit]) and [onCalibrated] restarts the tracking with them. Drives [FingerTouch] every frame and shows [TouchGuideView.Guide]s.
 * On the main thread.
 */
class FingerAlign(
    private val activity: ComponentActivity,
    private val follower: PuckFollower,
    private val show: (TouchGuideView.Guide?) -> Unit,
    private val log: (String) -> Unit,
    /** A new calibration was saved: the tracking is to read it again. */
    private val onCalibrated: () -> Unit,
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
    /** Since when the finger has been on the film, as the trackpad feels it (uptime); null while it is not. */
    private var touchedSinceMs: Long? = null
    /** Why the last lift took nothing, shown until [missUntilMs]. */
    private var missNote: String? = null
    private var missUntilMs = 0L

    val isRunning: Boolean
        get() = touch != null

    /** Starts over from the first target; false (and says why) when it cannot. */
    fun start(s: Session): Boolean {
        if (touch != null) return true
        if (!follower.isRunning) {
            log("指で合わせる：パックの追跡が止まっている（Follow puck を押す）")
            return false
        }
        if (follower.calibration == null) {
            log("指で合わせる：追跡がまだ始まっていない（少し待って押し直す）")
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
        touchedSinceMs = null
        missNote = null
        val near = if (follower.calibration?.isCameraGeneric == true) FingerTouch.NEAR_GENERIC_M else FingerTouch.NEAR_M
        touch = FingerTouch(targetsMm.map { (x, y) -> doubleArrayOf(x / MM_PER_M, y / MM_PER_M, 0.0) }, rounds = ROUNDS, nearM = near)
        frame = runCatching { AlignFrame(activity, s) }.getOrElse { e -> log("指で合わせる：枠を出せない: $e"); null }
        log("指で合わせる：パックを $ROUNDS か所に置き、それぞれで印 1〜5 を順に人差し指の爪の先で触ってタップする（いまのレンズ：${follower.calibration?.lensSource}、カメラの位置：${follower.calibration?.headSource}）")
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
        touchedSinceMs = null
        missNote = null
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
            guide(t, "パックが見えない：フィルムをカメラに向ける")
            return
        }
        val worldToHead = onPuck.headToWorld.inverse()
        val fingertips = tips.mapNotNull { it.get()?.let(worldToHead::apply) }
        when (val step = t.sample(now, onPuck.faceToHead, fingertips)) {
            is FingerTouch.Step.Waiting -> {
                val note = missNote?.takeIf { now < missUntilMs }
                    ?: (if (touchedSinceMs != null) "パッドに触れている。止めてから指を離す" else null)
                    ?: step.distanceM?.let { "指先から印まで %.0f mm。爪の先を十字に当てて止め、指を離す".format(it * MM_PER_M) }
                    ?: "指が見えない：手をグラスの前に"
                guide(t, note)
                if (now - lastLogMs >= LOG_EVERY_MS) {
                    lastLogMs = now
                    log("指で合わせる：印 ${step.target + 1} を待つ（$note）")
                }
            }
            FingerTouch.Step.Done -> finish(t)
            else -> Unit // a frame takes nothing: only a lift does
        }
    }

    /**
     * The finger touched the film ([down]) or lifted from it, at [timeMs] (uptime), as the trackpad under it felt:
     * a lift takes the target the finger rested on while touching. Touches while the puck is still to be held to its
     * frame are left alone.
     */
    fun onPadTouch(down: Boolean, timeMs: Long) {
        val t = touch ?: return
        if (finished) return
        if (down) {
            // Kept even while the puck is held to its frame: a finger laid then counts once the round's targets start
            touchedSinceMs = timeMs
            if (placed) guide(t, "パッドに触れている。止めてから指を離す")
            return
        }
        val since = touchedSinceMs ?: return
        touchedSinceMs = null
        if (placed) onStep(t, t.tap(timeMs, since))
    }

    private fun onStep(t: FingerTouch, step: FingerTouch.Step) {
        when (step) {
            is FingerTouch.Step.Waiting -> Unit
            is FingerTouch.Step.Missed -> {
                val note = when (step.why) {
                    FingerTouch.Miss.NOT_NEAR -> "取れない：指先が印 ${step.target + 1} の近くに無かった"
                    FingerTouch.Miss.MOVING -> "取れない：指かパックが動いていた。爪の先を当てて少し止めてから離す"
                }
                // Kept up a moment: the frames' notes would replace it at once
                missNote = note
                missUntilMs = SystemClock.uptimeMillis() + MISS_SHOWN_MS
                guide(t, note)
                log("指で合わせる：$note")
            }
            is FingerTouch.Step.Took -> {
                missNote = null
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
                        guide(t, "次は：${PLACES[t.round].label}")
                    }
                    else -> guide(t, "印 ${step.target + 1} を取った")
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
            guide(t, "頭の位置が取れていない", placing = true)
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
                "枠まで %.0f mm、%.0f°（合わないときは Clear align で前の結果を消す）"
                    .format(roundTo(it[0] * MM_PER_M, NOTE_MM_STEP), roundTo(it[1], NOTE_DEG_STEP))
            } ?: "パックが見えない：フィルムをカメラに向ける"
            guide(t, note, placing = true)
            return
        }
        val since = onFrameSinceMs ?: now.also { onFrameSinceMs = it }
        if (now - since < ON_FRAME_MS) {
            guide(t, "枠に合っている。そのまま", placing = true)
            return
        }
        placed = true
        frame?.hide()
        log("指で合わせる：${t.round + 1}/$ROUNDS か所目の枠に合った（${place.label}）。印を触る")
        guide(t, "パックをそのまま止めて、印に爪の先を当てて止め、指を離す")
    }

    /** The puck seen just now lies on the frame at [wanted] (in the head's axes). */
    private fun isOnFrame(now: Long, wanted: Rigid): Boolean {
        val onPuck = follower.latest()?.takeIf { now - it.uptimeMs <= SAMPLE_FRESH_MS } ?: return false
        val diff = onPuck.panelToHead.differenceTo(wanted)
        return diff[0] <= FRAME_NEAR_M && diff[1] <= FRAME_NEAR_DEG
    }

    /** Shows the guide when it changed. */
    private fun guide(t: FingerTouch, note: String, placing: Boolean = false) {
        val round = t.round.coerceAtMost(ROUNDS - 1)
        val next = if (t.isDone) targetsMm.size else t.next
        val g = TouchGuideView.Guide(targetsMm, next, note, round, ROUNDS, PLACES[round], placing, touching = touchedSinceMs != null)
        if (g == shown) return
        shown = g
        show(g)
    }

    private fun finish(t: FingerTouch) {
        if (finished) return
        finished = true
        val c = follower.calibration
        val result = c?.let { judge(t, it) }
        if (c != null && result != null) {
            val (fit, note) = result
            val focalScale = c.focalScale * fit.depthScale
            saveFit(activity, c.isGenericStart, SavedFit(fit.cameraToHead, focalScale, c.baseFx))
            log("指で合わせる：カメラの位置を決めた（${describeCamera(fit.cameraToHead)}、残りのずれ %.1f mm）%s。保存した"
                .format(fit.rmsM * MM_PER_M, note))
        }
        guide(t, "おわり")
        // Leaves the guide up a moment, then the puck screen is the app's again, tracked with what was found. Stopped
        // meanwhile (by the button or a pause), the result is applied all the same; only a new alignment begun meanwhile
        // keeps the tracking it started with (the result is still read at the tracking's next start)
        activity.lifecycleScope.launch {
            delay(DONE_SHOWN_MS)
            if (touch === t) stop()
            if (result != null && touch == null) onCalibrated()
        }
    }

    /**
     * The camera's place (and the focal length's factor, applied only to the model's lens) from the touches, with a note
     * on the focal length; null, said in the log, when the touches do not give a believable one.
     */
    private fun judge(t: FingerTouch, c: CameraCalibration): Pair<CameraFit.Result, String>? {
        val scaled = t.fitCamera(c.cameraToHead, fitDepthScale = true)
        val rigid = t.fitCamera(c.cameraToHead, fitDepthScale = false)
        if (scaled == null || rigid == null) {
            log("指で合わせる：印が一直線に並んでいてカメラの位置を決められない。やり直す")
            return null
        }
        val scaleNote = "焦点距離は ×%.3f が合う（剛体のままなら残り %.1f mm）".format(scaled.depthScale, rigid.rmsM * MM_PER_M)
        val fit = if (c.isModelLens) scaled else rigid
        val focalScale = c.focalScale * fit.depthScale
        return when {
            focalScale !in CameraFit.MIN_SCALE..CameraFit.MAX_SCALE -> null.also {
                log("指で合わせる：焦点距離の倍率が合わせて ×%.3f になり、大きすぎる。保存しない。Clear align で前の結果を消してやり直す".format(focalScale))
            }
            c.isModelLens && CameraFit.isAtEdge(scaled.depthScale) -> null.also {
                log("指で合わせる：焦点距離の倍率が決まらない（$scaleNote）。保存しない。距離を変えてやり直す")
            }
            fit.rmsM > MAX_RMS_M -> null.also {
                log("指で合わせる：印どうしが合わない（残りのずれ %.1f mm）。保存しない。やり直す".format(fit.rmsM * MM_PER_M))
            }
            !isBelievable(fit.cameraToHead) -> null.also {
                log("指で合わせる：カメラの位置がありえない（${describeCamera(fit.cameraToHead)}）。保存しない。やり直す")
            }
            c.isModelLens -> fit to "、$scaleNote。焦点距離を直した"
            else -> fit to "、$scaleNote。レンズは AuraCalib の値のまま"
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
        /** A miss's reason stays in the guide this long. */
        private const val MISS_SHOWN_MS = 2000L
        /**
         * Where and how to hold the puck each round: different sides and tilts, so a turn is told from a shift, and
         * distances apart, so the focal length is told from where the camera is. Within easy reach of the other hand's
         * finger (55 cm was too far to touch on the device). With a fingertip off by up to 4 mm the focal length's factor
         * is told to about 4 % (2 % from 25 to 55 cm), which matters only for the model's lens ([CameraFitTest]).
         */
        private val PLACES = listOf(
            PuckPlace("1：正面、30 cm、まっすぐ", across = 0f, distanceM = 0.30f, yawDeg = 0f, pitchDeg = 0f),
            PuckPlace("2：少し左、25 cm、右の辺を奥へ 25°", across = -0.6f, distanceM = 0.25f, yawDeg = 25f, pitchDeg = 0f),
            PuckPlace("3：少し右、40 cm、上を奥へ 25°", across = 0.6f, distanceM = 0.40f, yawDeg = 0f, pitchDeg = 25f),
        )
        private val ROUNDS = PLACES.size
        /** The points should agree to within this after the fit, or the touches were off. */
        private const val MAX_RMS_M = 0.006
        /**
         * A camera farther than this from the head's centre, or turned more than this from the model's, is not where it
         * is but a mistake.
         */
        private const val MAX_CAMERA_FROM_HEAD_M = 0.15
        private const val MAX_CAMERA_TURN_DEG = 10.0
        /** A saved fit is for the lens it was made with: a base focal length further off than this is another lens. */
        private const val SAME_LENS = 1e-3
        private const val PREFS = "finger_align"
        private const val KEY_FIT = "camera_fit"
        /** The fit made from [CameraCalibration.generic], kept apart so that trying it leaves the real one as it was. */
        private const val KEY_FIT_GENERIC = "camera_fit_generic"
        /** What earlier versions saved: a correction on top of AuraCalib's camera, no longer read. */
        private const val KEY_OLD = "correction"
        private const val SAVED_VALUES = 14

        /** What aligning by finger found: the camera on the head, the factor for the focal lengths, and the lens's base fx. */
        class SavedFit(val cameraToHead: Rigid, val focalScale: Double, val baseFx: Double)

        private fun key(genericStart: Boolean) = if (genericStart) KEY_FIT_GENERIC else KEY_FIT

        /** Saves [fit] (or, null, clears it) for a calibration started from [CameraCalibration.generic] or not. */
        fun saveFit(context: Context, genericStart: Boolean, fit: SavedFit?) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
                remove(KEY_OLD)
                if (fit == null) remove(key(genericStart))
                else putString(key(genericStart), (fit.cameraToHead.rows() + fit.focalScale + fit.baseFx).joinToString(","))
            }.apply()
        }

        /** The fit saved by the last alignment; null when there is none, or (said through [log]) when it is unusable. */
        fun loadFit(context: Context, genericStart: Boolean, log: (String) -> Unit): SavedFit? {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(genericStart), null) ?: return null
            val values = saved.split(',').mapNotNull { it.toDoubleOrNull() }
            val camera = values.takeIf { it.size == SAVED_VALUES }?.let { Rigid.fromRows(it.take(12)) }
            return when {
                camera == null -> null.also { log("追跡：指で合わせた結果が読めない（もう一度指で合わせる）") }
                !isBelievable(camera) || values[12] !in CameraFit.MIN_SCALE..CameraFit.MAX_SCALE -> null.also {
                    log("追跡：指で合わせた結果がありえない値なので使わない（もう一度指で合わせる）")
                }
                else -> SavedFit(camera, values[12], values[13])
            }
        }

        /** [c] with the fit saved by the last alignment, when it was made for the same lens; else [c] as it is. */
        fun withSavedFit(context: Context, c: CameraCalibration, log: (String) -> Unit): CameraCalibration {
            val fit = loadFit(context, c.isGenericStart, log) ?: return c
            if (!isForLens(fit, c)) {
                log("追跡：指で合わせた結果は別のレンズの値で求めたので使わない（もう一度指で合わせる）")
                return c
            }
            return c.withFit(fit.cameraToHead, fit.focalScale, "指で合わせた結果")
        }

        /** [fit] was made with [c]'s lens (its base focal length), so it can be put on it. */
        fun isForLens(fit: SavedFit, c: CameraCalibration): Boolean = kotlin.math.abs(fit.baseFx - c.baseFx) <= SAME_LENS * c.baseFx

        /** Near the head's centre, and turned as the model's camera is, give or take a little. */
        fun isBelievable(cameraToHead: Rigid): Boolean =
            norm(cameraToHead.translation) <= MAX_CAMERA_FROM_HEAD_M &&
                cameraToHead.differenceTo(CameraCalibration.MODEL_CAMERA_TO_HEAD)[1] <= MAX_CAMERA_TURN_DEG

        /** Where the camera is from the head's centre: right, up and ahead (cm), and how far it is turned from the model's. */
        fun describeCamera(cameraToHead: Rigid): String {
            val t = cameraToHead.translation
            return "右 %+.1f cm、上 %+.1f cm、前 %+.1f cm、機種の向きから %.1f°".format(t[0] * 100, t[1] * 100, -t[2] * 100,
                cameraToHead.differenceTo(CameraCalibration.MODEL_CAMERA_TO_HEAD)[1])
        }

        private fun roundTo(value: Double, step: Double): Double = kotlin.math.round(value / step) * step

        private fun norm(v: DoubleArray): Double = sqrt(v.sumOf { it * it })
    }
}
