package jp.smdlab.puckphone.host

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.util.concurrent.atomic.AtomicReference

/**
 * Follows the real puck by the [film] on its face, and [latest] gives where the puck screen should lie on it
 * (perception space, the tracking's), while the puck is seen. A pattern film is found by the system
 * ([PatternTracker]); an ArUco film by the camera, and AuraCalib's calibration and the head's tracking put it in the
 * world. Started and stopped on the main thread.
 */
class PuckFollower(private val activity: ComponentActivity, private val log: (String) -> Unit) {

    /**
     * Where the puck screen lies on the face, in the world (perception space), the face's width, and when it was seen;
     * [faceToHead]: the face in the head's axes, as the system or the camera and its calibration put it;
     * [headToWorld]: the head used for it; [panelToHead]: the puck screen in the head's axes.
     */
    class OnPuck(
        val panelToWorld: Rigid,
        val panelToHead: Rigid,
        val faceToHead: Rigid,
        val headToWorld: Rigid,
        val faceWidthM: Float,
        /** How many ArUco markers it was solved from; 0 for a pattern film. */
        val markers: Int,
        val uptimeMs: Long,
        /** A folio cover's opening angle, when its film was seen with the puck's (null: not seen). */
        val coverOpeningDeg: Float? = null,
        /** The turn sensor when the frame was taken, and how it lies on the face; null when it is not to be used. */
        val gyro: GyroAt? = null,
        /** As the camera alone had it, when gravity picked the plane's other pose; null when this is that. */
        val byCamera: OnPuck? = null,
    ) {
        /** The same sighting with the face turned to [faceToWorld]. */
        fun movedTo(faceToWorld: Rigid): OnPuck {
            val face = headToWorld.inverse() * faceToWorld
            return OnPuck(faceToWorld * PANEL_TO_FACE, face * PANEL_TO_FACE, face, headToWorld, faceWidthM, markers, uptimeMs, coverOpeningDeg, gyro, byCamera)
        }

        /**
         * The face in its other pose instead. The cover's angle is left out: the cover's own pose may be the one tipped
         * the same wrong way as the face's was, and against the right face it would read as folded.
         */
        fun insteadAt(faceToWorld: Rigid): OnPuck = movedTo(faceToWorld).let {
            OnPuck(it.panelToWorld, it.panelToHead, it.faceToHead, headToWorld, faceWidthM, markers, uptimeMs, null, gyro, byCamera = this)
        }
    }

    class GyroAt(val sensor: Rigid, val sensorToFace: Rigid)

    /** Which kind of film is on the puck; the back's and the folio cover's are ArUco only. */
    enum class Film(val label: String, val permissions: List<String>) {
        PATTERN("絵柄（OS の画像追跡）", listOf(PatternTracker.PERMISSION, HEAD_TRACKING)),
        ARUCO("ArUco（カメラと校正）", listOf(android.Manifest.permission.CAMERA, HEAD_TRACKING)),
    }

    var film = Film.PATTERN
        private set

    /** The other kind of film, from the next start: call while stopped. */
    fun nextFilm(): Film {
        check(!isRunning) { "the film is changed while following" }
        return Film.entries[(film.ordinal + 1) % Film.entries.size].also { film = it }
    }

    /** What helps the camera, each step with the ones before it; to compare them on the device. */
    enum class Assist(val label: String) {
        NONE("なし（カメラだけ）"),
        TIME("撮影の時刻をそろえる"),
        GYRO("撮影の時刻＋ジャイロ"),
    }

    @Volatile var assist = Assist.GYRO
        private set

    /** What helps a pattern film's poses, each with the ones before it; to compare them on the device. */
    enum class PatternHelp(val label: String) {
        NONE("なし（OS の位置のまま）"),
        LEAD("先読み $LEAD_MS ms"),
        GYRO("先読み $LEAD_MS ms＋ジャイロの向き"),
    }

    private var patternHelp = PatternHelp.GYRO

    /** The next help for the film in use; its name. */
    fun nextAssist(): String {
        if (film == Film.PATTERN) {
            patternHelp = PatternHelp.entries[(patternHelp.ordinal + 1) % PatternHelp.entries.size]
            return patternHelp.label
        }
        assist = Assist.entries[(assist.ordinal + 1) % Assist.entries.size]
        return assist.label
    }

    private val latestSeen = AtomicReference<OnPuck?>(null)
    private val head = AtomicReference<Rigid?>(null)
    private val headHistory = PoseHistory()
    private val gyro = PuckGyro(activity, log)
    /** How the turn sensor lies on the front face and on the back; kept over stops. Used on the camera thread. */
    private val frontAxes = GyroAxes(start = GyroAxes.AURA_FRONT)
    private val backAxes = GyroAxes()
    private var tookMsSum = 0.0
    private var timed = 0
    private var tipped = 0
    /** How far up by the sensor is from the world's y (°), smoothed over certain frames; gravity is trusted only while small. */
    private var upErrorDeg: Double? = null
    private var camera: PuckCamera? = null
    private val patterns = PatternTracker(activity, log)
    /** On the main thread. */
    private val patternLead = PoseLead()
    private val patternFacing = GyroFacing()
    /** Which pattern film [patternLead] and [patternFacing] are of. */
    private var ledFilm: Int? = null
    private var coverLogMs = 0L
    private val record = PoseRecord()
    private var session: Session? = null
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

    /** The calibration in use, once loaded; none for a pattern film, which needs none. */
    val calibration: CameraCalibration?
        get() = loaded.takeIf { film == Film.ARUCO }

    /** The next start reads the calibration again (after aligning by finger saved a new one). Call while stopped. */
    fun forgetCalibration() {
        loaded = null
        clearNudge() // a shift made for the old calibration
    }

    /** Started or starting. */
    val isRunning: Boolean
        get() = startJob != null

    /**
     * Where the puck screen goes, if the puck was seen just now: turned on since then as its gyro says, or with a
     * pattern film moved on as it went and turned as the gyro is. On the main thread.
     */
    fun latest(): OnPuck? {
        val seen = lastSeen() ?: return null
        if (film == Film.PATTERN) {
            if (patternHelp == PatternHelp.NONE) return seen
            // From when it was last seen, not from now: once hidden, the screen must not go on by itself
            return byGyro(patternLead.at(seen.uptimeMs + LEAD_MS)?.let(seen::movedTo) ?: seen)
        }
        val then = seen.gyro?.takeIf { assist == Assist.GYRO } ?: return seen
        val now = gyro.now() ?: return seen
        return seen.movedTo(GyroAxes.turned(seen.headToWorld * seen.faceToHead, then.sensorToFace, then.sensor, now))
    }

    /**
     * The puck to compare a fingertip with: a pattern film's as seen, since a pose led ahead would press the screen
     * against a finger that is not led; else [latest].
     */
    fun latestForFinger(): OnPuck? = if (film == Film.PATTERN) lastSeen()?.let(::byGyro) else latest()

    /** A pattern film's sighting turned as the gyro is now, while that is known and wanted. */
    private fun byGyro(seen: OnPuck): OnPuck {
        if (patternHelp != PatternHelp.GYRO) return seen
        // Not only now's: without an answer for a frame the screen would jump to the film's own turn and back
        val now = gyro.newest() ?: return seen
        return patternFacing.turned(seen.headToWorld * seen.faceToHead, now)?.let(seen::movedTo) ?: seen
    }

    /** As the camera last saw the puck, if just now, with nothing added: for measuring. */
    fun lastMeasured(): OnPuck? = lastSeen()?.let { it.byCamera ?: it }

    private fun lastSeen(): OnPuck? = latestSeen.get()?.takeIf { SystemClock.uptimeMillis() - it.uptimeMs < FRESH_MS }

    /** The head in the world (perception space) now, while tracked. */
    fun headNow(): Rigid? = head.get()

    /** [startJob] is set before [work] runs: run at once, it may already have failed and stopped, and would look running. */
    private fun begin(work: suspend () -> Unit) {
        val job = activity.lifecycleScope.launch(start = CoroutineStart.LAZY) { work() }
        startJob = job
        job.start()
    }

    /** With the session; says why when it cannot start. */
    fun start(session: Session) {
        if (startJob != null) return
        this.session = session
        if (film == Film.PATTERN) {
            gyro.start()
            begin {
                if (followHead(session)) patterns.follow(session, ::onFace)
                stop() // it returns only when it cannot start
            }
            return
        }
        begin {
            val c = loaded ?: withContext(Dispatchers.IO) { load() }?.also { loaded = it }
            if (c == null) {
                startJob = null
                return@begin
            }
            if (!followHead(session)) {
                startJob = null
                return@begin
            }
            val t = runCatching { PuckTracker(c) }.getOrElse { e ->
                log("追跡できない：検出器を作れない: $e")
                stop()
                return@begin
            }
            camera = PuckCamera(activity, c.width, c.height, log, onClosed = t::close) { pixels, taken -> onFrame(t, c, pixels, taken) }
                .also { it.start() }
            gyro.start()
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
        gyro.stop()
        session?.let(patterns::stop)
        session = null
        latestSeen.set(null)
        patternLead.clear()
        patternFacing.clear()
        setHead(null)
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
                    setHead(if (state.trackingState == TrackingState.TRACKING) state.devicePose.toRigid() else null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("追跡：頭の追跡が止まった: $e")
                setHead(null)
            }
        }
        return true
    }

    private fun setHead(pose: Rigid?) {
        head.set(pose)
        if (pose == null) headHistory.clear() else headHistory.add(SystemClock.elapsedRealtimeNanos(), pose)
    }

    /** The system sees the pattern film in this frame: on the main thread. */
    private fun onFace(faceToWorld: Rigid, film: Int, isNew: Boolean, coverToWorld: Rigid?) {
        val now = SystemClock.uptimeMillis()
        // From one film to another is no movement of the puck
        if (film != ledFilm) {
            patternLead.clear()
            patternFacing.clear()
        }
        ledFilm = film
        val gyroThen = gyro.at(SystemClock.elapsedRealtimeNanos() - POSE_LATE_NANOS)
        if (isNew) {
            patternLead.add(now, faceToWorld)
            gyroThen?.let { patternFacing.add(now, faceToWorld, it) }
        }
        val opening = coverToWorld?.let { cover ->
            // Against the face as the gyro had it when the film was seen: the system's own may be tipped
            openingOf(gyroThen?.let { patternFacing.turned(faceToWorld, it) } ?: faceToWorld, cover, now)
        }
        if (record.isOn) record.add(now, isNew, faceToWorld, gyro.now())
        val headToWorld = head.get() ?: return
        val faceToHead = headToWorld.inverse() * faceToWorld
        latestSeen.set(OnPuck(faceToWorld * PANEL_TO_FACE, faceToHead * PANEL_TO_FACE, faceToHead, headToWorld,
            (PuckFilm.FACE_WIDTH_MM / MM_PER_M).toFloat(), markers = 0, now, coverOpeningDeg = opening))
    }

    /** How far the folio cover is open, by its pattern film; null when its pose cannot be a hinged cover's. */
    private fun openingOf(faceToWorld: Rigid, coverToWorld: Rigid, now: Long): Float? {
        val opening = Folio.openingDeg(faceToWorld, coverToWorld)
        val offHinge = Folio.offHingeDeg(faceToWorld, coverToWorld)
        val isHinged = offHinge <= Folio.MAX_OFF_HINGE_DEG
        if (now - coverLogMs >= LOG_EVERY_MS) {
            coverLogMs = now
            log(if (isHinged) "追跡：フタの開き %.0f°（蝶番からのずれ %.0f°）".format(opening, offHinge)
                else "追跡：フタの絵柄は見えるが、縦の向きがパックと %.0f° 違うので使わない".format(offHinge))
        }
        return opening.takeIf { isHinged }
    }

    /** On the camera thread. [taken]: when, as elapsed realtime; null when not known. */
    private fun onFrame(t: PuckTracker, c: CameraCalibration, pixels: ByteArray, taken: Long?) {
        frames++
        val found = t.find(pixels)
        val help = assist
        // The head and the sensor as they were when the frame was taken, not now that the markers are found
        val headThen = if (help != Assist.NONE && taken != null) headHistory.at(taken) else null
        val headToWorld = headThen ?: head.get()
        if (taken != null) {
            tookMsSum += (SystemClock.elapsedRealtimeNanos() - taken) / NANOS_PER_MS
            timed++
        }
        if (found != null && headToWorld != null) {
            foundFrames++
            latestSeen.set(sighting(c, found, headToWorld, taken, help, sameMoment = headThen != null))
        }
        logTracking(t, found, headToWorld != null)
    }

    /**
     * Where the puck screen lies by [found], and what the gyro needs to turn it on from there. [sameMoment]:
     * [headToWorld] is the head as the frame was taken, so the camera's turns can be compared with the sensor's.
     */
    private fun sighting(c: CameraCalibration, found: PuckTracker.Found, headToWorld: Rigid, taken: Long?, help: Assist, sameMoment: Boolean): OnPuck {
        val n = nudge.get()
        val cameraToHead = Rigid(c.cameraToHead.rotation, DoubleArray(3) { c.cameraToHead.translation[it] + n[it] })
        val axes = if (found.onBack) backAxes else frontAxes
        val sensor = taken?.let(gyro::at)
        val certain = sameMoment && found.otherToCamera == null && found.markers >= (if (found.onBack) CERTAIN_MARKERS_BACK else CERTAIN_MARKERS) && found.rmsPx <= CERTAIN_RMS_PX
        val cameraToWorld = headToWorld * cameraToHead
        if (sensor != null && taken != null && certain) axes.add(taken, cameraToWorld * found.faceToCamera, sensor)
        val gyroAt = sensor?.let { s -> axes.sensorToFace?.let { GyroAt(s, it) } }
        if (gyroAt != null && certain) {
            val e = upError(cameraToWorld * found.faceToCamera, gyroAt)
            upErrorDeg = upErrorDeg?.let { it + (e - it) * UP_SMOOTHING } ?: e
        }
        val faceToHead = cameraToHead * found.faceToCamera
        val panelToHead = faceToHead * PANEL_TO_FACE
        val opening = found.coverToCamera?.let { Folio.openingDeg(found.faceToCamera, it) }
        val measured = OnPuck(headToWorld * panelToHead, panelToHead, faceToHead, headToWorld, (found.faceWidthMm / MM_PER_M).toFloat(),
            found.markers, SystemClock.uptimeMillis(), opening, gyroAt)
        if (help != Assist.GYRO || gyroAt == null) return measured
        return upright(found, cameraToWorld, gyroAt)?.let(measured::insteadAt) ?: measured
    }

    /** Of the plane's two poses, when both fit: the other one, in the world, if gravity says so clearly; else null. */
    private fun upright(found: PuckTracker.Found, cameraToWorld: Rigid, at: GyroAt): Rigid? {
        val other = cameraToWorld * (found.otherToCamera ?: return null)
        if ((upErrorDeg ?: return null) > UP_TRUSTED_DEG) return null
        if (upError(cameraToWorld * found.faceToCamera, at) - upError(other, at) < CLEARLY_DEG) return null
        tipped++
        return other
    }

    private fun upError(faceToWorld: Rigid, at: GyroAt) = GyroAxes.upErrorDeg(faceToWorld, at.sensorToFace, at.sensor)

    /** Every [LOG_EVERY_MS]: how the tracking does. */
    private fun logTracking(t: PuckTracker, found: PuckTracker.Found?, headTracked: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastLogMs < LOG_EVERY_MS) return
        lastLogMs = now
        val z = found?.faceToCamera?.translation?.get(2)
        log("追跡：%d/%d フレームで見つけた%s%s（いま見えるマーカー %s）".format(foundFrames, frames,
            found?.let { "、マーカー ${it.markers} 個、距離 %.0f mm、誤差 %.1f px".format((z ?: 0.0) * MM_PER_M, it.rmsPx) +
                (it.coverToCamera?.let { cover -> "、表紙 %.0f°".format(Folio.openingDeg(it.faceToCamera, cover)) } ?: "") } ?: "",
            if (headTracked) "" else "（頭の位置が取れていない）", t.lastIds))
        log("補助：${assist.label}。撮影から ${if (timed > 0) "%.0f ms".format(tookMsSum / timed) else "？（時刻が使えない）"}、" +
            "ジャイロ 表＝${stateOf(frontAxes)}・裏＝${stateOf(backAxes)}、上向きの差 ${upErrorDeg?.let { "%.0f°".format(it) } ?: "？"}、重力で選び直し $tipped 回")
        frames = 0
        foundFrames = 0
        tookMsSum = 0.0
        timed = 0
        tipped = 0
    }

    private fun stateOf(axes: GyroAxes): String {
        val rest = axes.unexplained?.let { "、合わない分 %.0f%%".format(it * 100) } ?: ""
        return (if (axes.sensorToFace != null) "使える" else "確認中") + rest
    }

    companion object {
        /** Seen longer ago than this: the puck screen goes back to its place beside the window. */
        const val FRESH_MS = 400L
        const val LOG_EVERY_MS = 3000L
        /**
         * How far ahead a pattern film's place is drawn, beyond the time since its pose arrived: of 50, 70, 100 ms and
         * none, this left the least over moving and stopping (tools/pose_lag.py) and looked best on the device.
         */
        private const val LEAD_MS = 70L
        /** The system's poses arrive this long after the puck was so (70 to 90 ms, by its gyro). */
        private const val POSE_LATE_NANOS = 70_000_000L
        private const val HEAD_TRACKING = "android.permission.HEAD_TRACKING"
        private const val MM_PER_M = 1000.0
        private const val NANOS_PER_MS = 1e6
        /** Gravity picks the plane's other pose only when it fits better by this much. */
        private const val CLEARLY_DEG = 10.0
        /** Gravity picks no pose while certain poses are further than this from it. */
        private const val UP_TRUSTED_DEG = 8.0
        private const val UP_SMOOTHING = 0.1
        /** A frame good enough to check the sensor by: with fewer markers or more error its pose is off by degrees. */
        private const val CERTAIN_MARKERS = 6
        /** The back film's are larger, and only eight. */
        private const val CERTAIN_MARKERS_BACK = 4
        private const val CERTAIN_RMS_PX = 1.2

        /**
         * The puck screen's axes (x right, y up, z toward the viewer, from its centre) on the face's (x right,
         * y down, z into the puck): facing out of the face, a millimetre above the film.
         */
        private val PANEL_TO_FACE = Rigid(
            doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0),
            doubleArrayOf(0.0, 0.0, -ABOVE_FILM_M),
        )
        private const val ABOVE_FILM_M = 0.001
    }
}
