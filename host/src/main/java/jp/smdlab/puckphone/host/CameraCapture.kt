package jp.smdlab.puckphone.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor

/**
 * Saves the glasses' camera frames as they are (the ones tracking will use, not the screen
 * recording), to calibrate the lens and compare the films on a PC:
 *
 *   <app files>/captures/<time>/camera_info.json   what the camera says about itself
 *   <app files>/captures/<time>/frame_00012.jpg    1280 x 720, a frame every [INTERVAL_MS]
 *   <app files>/captures/<time>/frames.csv         file, sensor time
 *   <app files>/captures/<time>/results.csv        per sensor time: exposure, ISO, focus, distortion mode
 *
 * Pull with `adb pull /sdcard/Android/data/jp.smdlab.puckphone.host/files/captures`.
 * The camera is the first one not facing the user, as TekkyuAR picks it.
 *
 * Every state change runs on the camera thread; the main thread only posts to it.
 */
class CameraCapture(context: Context, private val log: (String) -> Unit) {

    private enum class State { IDLE, OPENING, RUNNING }

    private val manager = context.getSystemService(CameraManager::class.java)
    private val root = File(context.getExternalFilesDir(null), "captures")
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    @Volatile private var state = State.IDLE
    /** Bumped by every stop, so callbacks of an earlier start close what they bring and do nothing else. */
    private var generation = 0
    private var closing = false

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var folder: File? = null
    private var frames: FileOutputStream? = null
    private var results: FileOutputStream? = null
    private var saved = 0
    private var lastSavedNanos = 0L

    /** True from the moment a start is under way until it stops. */
    val isActive: Boolean get() = state != State.IDLE

    /** Starts saving into a new folder, or stops. Needs the CAMERA permission. */
    fun toggle() {
        handler.post { if (state == State.IDLE) begin() else end("stopped") }
    }

    /** Logs every camera's own calibration (if it has one) and writes it to captures/camera_info.json. */
    fun describe() {
        handler.post { runCatching { writeInfo(root) }.onFailure { log("camera info: $it") } }
    }

    private fun writeInfo(dir: File) {
        val all = JSONArray()
        for (id in manager.cameraIdList) {
            val info = runCatching { describe(id, manager.getCameraCharacteristics(id)) }
                .getOrElse { JSONObject().put("id", id).put("error", it.toString()) }
            all.put(info)
            log("camera $id: ${info.optString("facing")}, intrinsics=${info.opt("intrinsics")}, distortion=${info.opt("distortion")}")
        }
        val json = JSONObject().put("cameras", all).put("chosen", chooseCamera() ?: JSONObject.NULL)
        dir.mkdirs()
        File(dir, "camera_info.json").writeText(json.toString(2))
    }

    private fun describe(id: String, c: CameraCharacteristics) = JSONObject().apply {
        put("id", id)
        put("facing", when (c.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> "front"
            CameraCharacteristics.LENS_FACING_BACK -> "back"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "external"
            else -> "unknown"
        })
        // fx, fy, cx, cy, skew in pixels of the pre-correction active array
        c.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.let { put("intrinsics", it.toJson()) }
        // k1, k2, k3, p1, p2 (Brown model)
        c.get(CameraCharacteristics.LENS_DISTORTION)?.let { put("distortion", it.toJson()) }
        c.get(CameraCharacteristics.LENS_POSE_TRANSLATION)?.let { put("poseTranslation", it.toJson()) }
        c.get(CameraCharacteristics.LENS_POSE_ROTATION)?.let { put("poseRotation", it.toJson()) }
        c.get(CameraCharacteristics.LENS_POSE_REFERENCE)?.let { put("poseReference", it) }
        c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.let { put("activeArray", it.toJson()) }
        c.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)?.let { put("preCorrectionArray", it.toJson()) }
        c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.let { put("physicalSizeMm", floatArrayOf(it.width, it.height).toJson()) }
        c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.let { put("focalLengthsMm", it.toJson()) }
        c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)?.let { put("minFocusDiopters", it.finiteOrNull()) }
        c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.let { put("afModes", JSONArray(it.toList())) }
        c.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)?.let { put("distortionCorrectionModes", JSONArray(it.toList())) }
        c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { put("exposureRangeNs", JSONArray(listOf(it.lower, it.upper))) }
        c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.YUV_420_888)
            ?.let { sizes -> put("yuvSizes", JSONArray(sizes.map { "${it.width}x${it.height}" })) }
    }

    private fun chooseCamera(): String? = manager.cameraIdList.firstOrNull {
        manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_FRONT
    } ?: manager.cameraIdList.firstOrNull()

    /** On the camera thread. Opens the camera and a new folder. */
    @SuppressLint("MissingPermission")
    private fun begin() {
        try {
            val id = chooseCamera() ?: return log("camera: none")
            val size = pickSize(id)
            val dir = File(root, SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())).apply { mkdirs() }
            folder = dir
            state = State.OPENING
            runCatching { writeInfo(dir) }.onFailure { log("camera info: $it (saving frames anyway)") }
            frames = FileOutputStream(File(dir, "frames.csv")).apply { write("file,sensor_ns,width,height\n".toByteArray()) }
            results = FileOutputStream(File(dir, "results.csv")).apply {
                write("sensor_ns,exposure_ns,iso,focus_diopters,focal_mm,af_mode,distortion_mode\n".toByteArray())
            }
            saved = 0
            lastSavedNanos = 0L
            val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 4)
            r.setOnImageAvailableListener({ onImage(it) }, handler)
            reader = r
            val mine = generation
            manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (mine != generation) return drop(camera)
                    device = camera
                    state = State.RUNNING
                    try {
                        startSession(id, camera, r)
                        log("camera $id: saving ${size.width}x${size.height} to ${dir.absolutePath}")
                    } catch (e: Exception) {
                        end("session: $e")
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    if (mine != generation) return drop(camera)
                    camera.close()
                    end("disconnected")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    if (mine != generation) return drop(camera)
                    camera.close()
                    end("error $error")
                }
            })
        } catch (e: Exception) {
            end("could not start: $e")
        }
    }

    /** A camera opened for a start that was stopped since. */
    private fun drop(camera: CameraDevice) {
        camera.close()
        if (closing) thread.quitSafely()
    }

    private fun pickSize(id: String): Size {
        val sizes = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        return sizes.firstOrNull { it.width == WIDTH && it.height == HEIGHT }
            ?: sizes.minByOrNull { kotlin.math.abs(it.width * it.height - WIDTH * HEIGHT) }
            ?: Size(WIDTH, HEIGHT)
    }

    private fun startSession(id: String, camera: CameraDevice, r: ImageReader) {
        val canTurnOffCorrection = manager.getCameraCharacteristics(id)
            .get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
            ?.contains(CameraCharacteristics.DISTORTION_CORRECTION_MODE_OFF) == true
        val mine = generation
        val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(r.surface)), executor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (mine != generation) return s.close()
                    session = s
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(r.surface)
                            // Calibration wants the raw lens; results.csv says what the camera really did
                            if (canTurnOffCorrection) {
                                set(CaptureRequest.DISTORTION_CORRECTION_MODE, CaptureRequest.DISTORTION_CORRECTION_MODE_OFF)
                            }
                        }.build()
                        s.setRepeatingRequest(request, object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, result: TotalCaptureResult) {
                                if (mine == generation) record(result)
                            }
                        }, handler)
                        if (!canTurnOffCorrection) log("camera: cannot turn off its distortion correction (see results.csv)")
                    } catch (e: Exception) {
                        end("session: $e")
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    if (mine == generation) end("session failed")
                }
            })
        camera.createCaptureSession(config)
    }

    /** On the camera thread: one line per frame the camera made, saved or not, to join with frames.csv. */
    private fun record(result: TotalCaptureResult) {
        val out = results ?: return
        val line = listOf(
            result.get(CaptureResult.SENSOR_TIMESTAMP),
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
            result.get(CaptureResult.SENSOR_SENSITIVITY),
            result.get(CaptureResult.LENS_FOCUS_DISTANCE),
            result.get(CaptureResult.LENS_FOCAL_LENGTH),
            result.get(CaptureResult.CONTROL_AF_MODE),
            result.get(CaptureResult.DISTORTION_CORRECTION_MODE),
        ).joinToString(",") { it?.toString() ?: "" }
        runCatching { out.write("$line\n".toByteArray()) }
    }

    /** On the camera thread. */
    private fun onImage(r: ImageReader) {
        try {
            val image = r.acquireLatestImage() ?: return
            image.use {
                val now = it.timestamp
                if (now - lastSavedNanos < INTERVAL_MS * 1_000_000L || saved >= MAX_FRAMES) return
                lastSavedNanos = now
                val dir = folder ?: return
                val name = "frame_%05d.jpg".format(saved)
                FileOutputStream(File(dir, name)).use { out ->
                    YuvImage(toNv21(it), ImageFormat.NV21, it.width, it.height, null)
                        .compressToJpeg(Rect(0, 0, it.width, it.height), JPEG_QUALITY, out)
                }
                frames?.write("$name,$now,${it.width},${it.height}\n".toByteArray())
                saved++
                if (saved % LOG_EVERY == 0) log("camera: $saved frames")
                if (saved == MAX_FRAMES) log("camera: $MAX_FRAMES frames, the most; stop and start again for more")
            }
        } catch (e: Exception) {
            end("saving a frame failed: $e")
        }
    }

    /** On the camera thread: closes everything of the current start and ignores its late callbacks. */
    private fun end(why: String) {
        val wasActive = state != State.IDLE
        generation++
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        runCatching { frames?.close() }
        runCatching { results?.close() }
        if (wasActive) log("camera: $why, $saved frames in ${folder?.name}") else log("camera: $why")
        session = null
        device = null
        reader = null
        frames = null
        results = null
        state = State.IDLE
    }

    fun close() {
        handler.post {
            val opening = state == State.OPENING
            closing = true
            if (state != State.IDLE) end("closed")
            // An open under way still calls back; drop() closes that camera, then ends the thread
            if (!opening) thread.quitSafely()
        }
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val INTERVAL_MS = 200L
        const val MAX_FRAMES = 1500
        const val JPEG_QUALITY = 95
        const val LOG_EVERY = 25
    }
}

/** NV21 bytes (Y, then interleaved V U) from a YUV_420_888 image, whatever its strides. */
private fun toNv21(image: Image): ByteArray {
    val w = image.width
    val h = image.height
    val out = ByteArray(w * h * 3 / 2)
    val y = image.planes[0]
    var pos = 0
    for (row in 0 until h) {
        if (y.pixelStride == 1) {
            y.buffer.position(row * y.rowStride)
            y.buffer.get(out, pos, w)
            pos += w
        } else {
            for (col in 0 until w) out[pos++] = y.buffer.get(row * y.rowStride + col * y.pixelStride)
        }
    }
    val u = image.planes[1]
    val v = image.planes[2]
    for (row in 0 until h / 2) {
        for (col in 0 until w / 2) {
            out[pos++] = v.buffer.get(row * v.rowStride + col * v.pixelStride)
            out[pos++] = u.buffer.get(row * u.rowStride + col * u.pixelStride)
        }
    }
    return out
}

private fun Float.finiteOrNull(): Any = if (isFinite()) toDouble() else JSONObject.NULL

/** NaN would make JSONObject.toString throw, so it becomes null. */
private fun FloatArray.toJson() = JSONArray(map { it.finiteOrNull() })
private fun Rect.toJson() = JSONArray(listOf(left, top, width(), height()))
