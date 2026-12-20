package jp.smdlab.puckphone.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.Executor

/**
 * The glasses' camera as grey frames of [width] x [height] (its Y plane), each given to [onFrame]
 * on the camera's own thread with its time (the sensor's, ns). The pixels are reused: copy what you keep.
 * After an error it opens again. [close] ends it; [onClosed] then runs on the camera's thread, after the last frame.
 */
class PuckCamera(
    context: Context,
    private val width: Int,
    private val height: Int,
    private val log: (String) -> Unit,
    private val onClosed: () -> Unit = {},
    private val onFrame: (pixels: ByteArray, timeNanos: Long) -> Unit,
) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("puck camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private var reader: ImageReader? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var grey = ByteArray(0)
    /** Bumped by every open and close, so callbacks of an older open are dropped. */
    private var generation = 0
    /** Between asking for the camera and having it (or giving up). */
    private var opening = false
    private var closed = false
    private var failures = 0
    private var lastFailureLogMs = 0L
    private var wrongSizeLogged = false

    fun start() = handler.post { if (!closed && device == null && !opening) open() }

    /** Stops for good, then ends the thread. */
    fun close() = handler.post {
        closed = true
        closeCamera()
        runCatching(onClosed).onFailure { log("追跡の後片付けに失敗: $it") }
        thread.quitSafely()
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        closeCamera() // what a failed open left
        val mine = ++generation
        val id = runCatching { manager.cameraIdList.firstOrNull() }.getOrNull() ?: return log("カメラが見つからない")
        opening = true
        val r = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, MAX_IMAGES)
        r.setOnImageAvailableListener({ take(it) }, handler)
        reader = r
        runCatching {
            manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (mine != generation) return camera.close()
                    opening = false
                    device = camera
                    startSession(camera, r, mine)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (mine == generation) openAgain("カメラが切れた")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (mine == generation) openAgain("カメラのエラー $error")
                }
            })
        }.onFailure { openAgain("カメラを開けない: $it") }
    }

    /** After the camera was lost (another app may hold it): everything closed, then open again in a while. */
    private fun openAgain(why: String) {
        closeCamera()
        failures++
        log("$why（${REOPEN_MS} ms 後にもう一度開く）")
        handler.postDelayed({ if (!closed && device == null && !opening) open() }, REOPEN_MS * minOf(failures, MAX_BACKOFF))
    }

    private fun startSession(camera: CameraDevice, r: ImageReader, mine: Int) {
        val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(r.surface)), executor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (mine != generation) return s.close()
                    session = s
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(r.surface) }.build()
                        s.setRepeatingRequest(request, null, handler)
                        failures = 0
                        log("カメラ ${camera.id}：${width}×$height でパックを追う")
                    }.onFailure { log("カメラを動かせない: $it") }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) = log("カメラのセッションを作れない")
            })
        runCatching { camera.createCaptureSession(config) }.onFailure { log("カメラのセッションを作れない: $it") }
    }

    private fun take(r: ImageReader) {
        val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        image.use {
            if (it.width != width || it.height != height) {
                if (!wrongSizeLogged) log("カメラの画像が ${it.width}×${it.height}（校正は ${width}×$height）：使えない")
                wrongSizeLogged = true
                return
            }
            runCatching { onFrame(greyOf(it), it.timestamp) }.onFailure { e ->
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastFailureLogMs >= FAILURE_LOG_MS) log("フレームの処理に失敗（続ける）: $e")
                lastFailureLogMs = now
            }
        }
    }

    private fun greyOf(image: Image): ByteArray {
        if (grey.size != width * height) grey = ByteArray(width * height)
        val plane = image.planes[0]
        val buffer = plane.buffer
        for (row in 0 until height) {
            val start = row * plane.rowStride
            if (plane.pixelStride == 1) {
                buffer.position(start)
                buffer.get(grey, row * width, width)
            } else {
                for (col in 0 until width) grey[row * width + col] = buffer.get(start + col * plane.pixelStride)
            }
        }
        return grey
    }

    private fun closeCamera() {
        generation++
        opening = false
        session?.close()
        session = null
        device?.close()
        device = null
        reader?.close()
        reader = null
    }

    private companion object {
        const val MAX_IMAGES = 3
        const val REOPEN_MS = 500L
        const val MAX_BACKOFF = 10
        const val FAILURE_LOG_MS = 3000L
    }
}
