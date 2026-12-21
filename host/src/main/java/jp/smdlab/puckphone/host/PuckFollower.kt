package jp.smdlab.puckphone.host

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.math.Pose
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.util.concurrent.atomic.AtomicReference

/**
 * Follows the real puck: the camera finds the film on its face, AuraCalib's calibration and the head's
 * tracking put it in the world, and [latest] gives where the puck screen should lie on it (perception
 * space, the tracking's), while the puck is seen. Started and stopped on the main thread.
 */
class PuckFollower(private val activity: ComponentActivity, private val log: (String) -> Unit) {

    /**
     * Where the puck screen lies on the face, in the world (perception space), the face's width, and when it was seen;
     * [faceToHead]: the face in the head's axes as the camera and its calibration put it;
     * [headToWorld]: the head used for it; [panelToHead]: the puck screen in the head's axes.
     */
    class OnPuck(
        val panelToWorld: Rigid,
        val panelToHead: Rigid,
        val faceToHead: Rigid,
        val headToWorld: Rigid,
        val faceWidthM: Float,
        val markers: Int,
        val uptimeMs: Long,
        /** A folio cover's opening angle, when its film was seen with the puck's (null: not seen). */
        val coverOpeningDeg: Float? = null,
    )

    private val latestSeen = AtomicReference<OnPuck?>(null)
    private val head = AtomicReference<Rigid?>(null)
    private var camera: PuckCamera? = null
    /** Loading OpenCV and the calibration (off the main thread), then starting; null when stopped. */
    private var startJob: Job? = null
    private var headJob: Job? = null
    /** Loaded once: they do not change while the app runs. */
    private var loaded: CameraCalibration? = null
    private var lastLogMs = 0L
    private var frames = 0
    private var foundFrames = 0

    /**
     * A shift set by hand (m, in the head's axes: right, up, toward the viewer) added to where the camera is on the
     * head, so the puck screen moves by as much; 0 until set. Read on the camera thread.
     */
    private val nudge = java.util.concurrent.atomic.AtomicReference(DoubleArray(3))

    val nudgeM: DoubleArray
        get() = nudge.get().copyOf()

    /** Moves the shift by [d] (m, head axes). */
    fun nudgeBy(d: DoubleArray) {
        nudge.updateAndGet { n -> DoubleArray(3) { n[it] + d[it] } }
    }

    fun clearNudge() = nudge.set(DoubleArray(3))

    /** The calibration in use, once loaded. */
    val calibration: CameraCalibration?
        get() = loaded

    /** The next start reads the calibration again (after aligning by finger saved a new one). Call while stopped. */
    fun forgetCalibration() {
        loaded = null
        clearNudge() // a shift made for the old calibration
    }

    /** Started or starting. */
    val isRunning: Boolean
        get() = startJob != null

    /** Where the puck screen goes, if the puck was seen just now. */
    fun latest(): OnPuck? = latestSeen.get()?.takeIf { SystemClock.uptimeMillis() - it.uptimeMs < FRESH_MS }

    /** The head in the world (perception space) now, while tracked. */
    fun headNow(): Rigid? = head.get()

    /** With the session; says why when it cannot start. */
    fun start(session: Session) {
        if (startJob != null) return
        startJob = activity.lifecycleScope.launch {
            val c = loaded ?: withContext(Dispatchers.IO) { load() }?.also { loaded = it }
            if (c == null) {
                startJob = null
                return@launch
            }
            if (!followHead(session)) {
                startJob = null
                return@launch
            }
            val t = runCatching { PuckTracker(c) }.getOrElse { e ->
                log("追跡できない：検出器を作れない: $e")
                stop()
                return@launch
            }
            camera = PuckCamera(activity, c.width, c.height, log, onClosed = t::close) { pixels, _ -> onFrame(t, c, pixels) }
                .also { it.start() }
            log("追跡：パックのフィルムを探す（レンズ %.0f px：%s、カメラは頭の中心から %.1f cm：%s）".format(c.fx, c.lensSource,
                100 * kotlin.math.sqrt(c.cameraToHead.translation.sumOf { it * it }), c.headSource))
        }
    }

    fun stop() {
        val wasRunning = startJob != null
        startJob?.cancel()
        startJob = null
        headJob?.cancel()
        headJob = null
        // The tracker is released on the camera's thread once the camera is closed (onClosed)
        camera?.close()
        camera = null
        latestSeen.set(null)
        head.set(null)
        if (wasRunning) log("追跡：止めた")
    }

    /** Off the main thread: OpenCV's library and AuraCalib's calibration (its provider may have to start first). */
    private fun load(): CameraCalibration? {
        if (!OpenCVLoader.initLocal()) {
            log("追跡：OpenCV を読み込めない")
            return null
        }
        val generic = CameraCalibration.isGenericStart(activity)
        // In the test the model's values are not used, so what read() says about them would mislead
        val measured = CameraCalibration.read(activity, { if (!generic) log("追跡：$it") }) { log("追跡できない：$it") } ?: return null
        val read = if (generic) {
            measured.startedGeneric().also {
                log(if (it.isModelLens) "追跡：試験：AuraCalib のレンズが無いので、レンズも汎用の推定値（画角 %.0f°、歪みなし）。カメラの位置は頭の中心から始める".format(CameraCalibration.GENERIC_FOV_DEG)
                    else "追跡：試験：レンズは AuraCalib の値（フィルムかボードで測ったもの）、カメラの位置は汎用の推定値（頭の中心）から始める")
            }
        } else {
            measured
        }
        return FingerAlign.withSavedFit(activity, read, log)
    }

    private fun followHead(session: Session): Boolean {
        val configured = runCatching { session.configure(session.config.copy(deviceTracking = DeviceTrackingMode.LAST_KNOWN)) }
            .getOrElse { e -> log("追跡できない：頭の追跡を設定できない: $e"); return false }
        if (configured !is SessionConfigureSuccess) {
            log("追跡できない：頭の追跡を設定できない（権限 android.permission.HEAD_TRACKING は？）: $configured")
            return false
        }
        headJob = activity.lifecycleScope.launch {
            try {
                ArDevice.getInstance(session).state.collect { state ->
                    head.set(if (state.trackingState == TrackingState.TRACKING) rigidOf(state.devicePose) else null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("追跡：頭の追跡が止まった: $e")
                head.set(null)
            }
        }
        return true
    }

    /** On the camera thread. */
    private fun onFrame(t: PuckTracker, c: CameraCalibration, pixels: ByteArray) {
        frames++
        val found = t.find(pixels)
        val headToWorld = head.get()
        if (found != null && headToWorld != null) {
            foundFrames++
            val n = nudge.get()
            val cameraToHead = Rigid(c.cameraToHead.rotation, DoubleArray(3) { c.cameraToHead.translation[it] + n[it] })
            val faceToHead = cameraToHead * found.faceToCamera
            val panelToHead = faceToHead * PANEL_TO_FACE
            val panelToWorld = headToWorld * panelToHead
            val opening = found.coverToCamera?.let { Folio.openingDeg(found.faceToCamera, it) }
            latestSeen.set(OnPuck(panelToWorld, panelToHead, faceToHead, headToWorld, (found.faceWidthMm / MM_PER_M).toFloat(), found.markers, SystemClock.uptimeMillis(), opening))
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastLogMs >= LOG_EVERY_MS) {
            lastLogMs = now
            val z = found?.faceToCamera?.translation?.get(2)
            log("追跡：%d/%d フレームで見つけた%s%s（いま見えるマーカー %s）".format(foundFrames, frames,
                found?.let { "、マーカー ${it.markers} 個、距離 %.0f mm、誤差 %.1f px".format((z ?: 0.0) * MM_PER_M, it.rmsPx) +
                    (it.coverToCamera?.let { cover -> "、表紙 %.0f°".format(Folio.openingDeg(it.faceToCamera, cover)) } ?: "") } ?: "",
                if (headToWorld == null) "（頭の位置が取れていない）" else "", t.lastIds))
            frames = 0
            foundFrames = 0
        }
    }

    companion object {
        /** Seen longer ago than this: the puck screen goes back to its place beside the window. */
        const val FRESH_MS = 400L
        const val LOG_EVERY_MS = 3000L
        private const val MM_PER_M = 1000.0

        /**
         * The puck screen's axes (x right, y up, z toward the viewer, from its centre) on the face's (x right,
         * y down, z into the puck): facing out of the face, a millimetre above the film.
         */
        private val PANEL_TO_FACE = Rigid(
            doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0),
            doubleArrayOf(0.0, 0.0, -ABOVE_FILM_M),
        )
        private const val ABOVE_FILM_M = 0.001

        /** A pose as a transform; null when it is not a usable one. */
        private fun rigidOf(p: Pose): Rigid? {
            val r = p.rotation
            val t = p.translation
            val values = listOf(r.x, r.y, r.z, r.w, t.x, t.y, t.z)
            if (values.any { !it.isFinite() } || r.x * r.x + r.y * r.y + r.z * r.z + r.w * r.w < MIN_NORM) return null
            return Rigid.fromQuaternion(r.x.toDouble(), r.y.toDouble(), r.z.toDouble(), r.w.toDouble(),
                doubleArrayOf(t.x.toDouble(), t.y.toDouble(), t.z.toDouble()))
        }
        private const val MIN_NORM = 0.5f
    }
}
