package jp.smdlab.puckphone.host

import android.app.Activity
import android.content.Context
import android.net.Uri
import kotlin.math.tan

/**
 * The glasses' camera: the lens, and where the camera is on the head. Both are needed to put a thing the camera tracks
 * where it really is. Each comes from AuraCalib (its ContentProvider) when it measured it, or else is the model's
 * (MODEL_LENS, [MODEL_CAMERA_TO_HEAD]); aligning by finger then puts the camera on the head and, for the model's lens,
 * corrects its focal lengths ([withFit]).
 */
class CameraCalibration(
    /** The lens for frames of [width] x [height]: focal lengths and centre in px, distortion k1 k2 p1 p2 k3. */
    val width: Int,
    val height: Int,
    val fx: Double,
    val fy: Double,
    val cx: Double,
    val cy: Double,
    val distortion: DoubleArray,
    /** Camera axes as OpenCV's (x right, y down, z ahead) to the head's as Jetpack XR's (x right, y up, z back). */
    val cameraToHead: Rigid,
    /** The lens is the model's, not this camera's as AuraCalib measured it. */
    val isModelLens: Boolean,
    /** Where [cameraToHead] came from, to tell the user. */
    val headSource: String,
    /** The factor the focal lengths were corrected by (1: as measured, or the model's). */
    val focalScale: Double = 1.0,
    /** The camera on the head started from [generic]'s (and the lens too, unless AuraCalib measured it): a test of calibrating with the film alone. */
    val isGenericStart: Boolean = false,
) {
    /** The focal length across before any correction by finger: tells whether a saved fit was made for this lens. */
    val baseFx: Double
        get() = fx / focalScale

    /** The camera on the head is still [generic]'s guess (the head's centre), a few cm from the real one. */
    val isCameraGeneric: Boolean
        get() = isGenericStart && headSource == GENERIC_SOURCE

    val lensSource: String
        get() = (if (!isModelLens) "AuraCalib" else if (isGenericStart) GENERIC_SOURCE else "機種の既定値") + if (focalScale != 1.0) "、焦点距離 ×%.3f".format(focalScale) else ""

    /**
     * For trying the film alone: the lens AuraCalib measured (with the film, say) if it did, else [generic]'s (the
     * model's would be this very device's), and the camera on the head from [generic], so aligning by finger finds it.
     */
    fun startedGeneric(): CameraCalibration =
        if (isModelLens) generic()
        else CameraCalibration(width, height, fx, fy, cx, cy, distortion, generic().cameraToHead, isModelLens = false,
            headSource = GENERIC_SOURCE, focalScale = focalScale, isGenericStart = true)

    /** With the camera on the head as aligning by finger found it, and the base focal lengths times [focalScale]. */
    fun withFit(cameraToHead: Rigid, focalScale: Double, headSource: String): CameraCalibration =
        CameraCalibration(width, height, baseFx * focalScale, fy / this.focalScale * focalScale, cx, cy, distortion,
            cameraToHead, isModelLens, headSource, focalScale, isGenericStart)

    companion object {
        /** Intent extra (boolean): start from [generic], ignoring AuraCalib and the model's values. */
        const val EXTRA_GENERIC_START = "generic_start"
        private const val GENERIC_SOURCE = "汎用の推定値"

        /**
         * Whether [activity] was started to try [generic] (adb: `am start -S ... --ez generic_start true`). The flag stays
         * with the activity's intent, so a test is ended by starting it again with -S and without the flag.
         */
        fun isGenericStart(activity: Activity): Boolean = activity.intent?.getBooleanExtra(EXTRA_GENERIC_START, false) == true
        private const val AUTHORITY = "jp.smdlab.auracalib.lens"
        private val LENS_COLUMNS = listOf("fx", "fy", "cx", "cy")
        private val DISTORTION_COLUMNS = listOf("k1", "k2", "p1", "p2", "k3")
        private val HEAD_COLUMNS = (0 until 3).flatMap { r -> (0 until 4).map { c -> "m$r$c" } }

        /** The model's lens: an AURA's camera as AuraCalib measured it on 2026-12-20 (60 views of its board, 0.26 px). */
        private const val MODEL_WIDTH = 1280
        private const val MODEL_HEIGHT = 720
        private val MODEL_LENS = listOf(870.21, 872.92, 632.72, 364.64)
        private val MODEL_DISTORTION = doubleArrayOf(-0.0312, -0.0564, 0.0033, -0.0016, 0.158)

        /**
         * The model's camera on the head (AuraCalib, 2026-12-20): its axes turned to the head's, 0.7 cm left of the
         * head's centre, 2.2 cm up and 2.3 cm ahead. Only a start: aligning by finger finds this camera's.
         */
        val MODEL_CAMERA_TO_HEAD = Rigid(doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0), doubleArrayOf(-0.007, 0.022, -0.023))

        /** The field of view across AuraCalib also guesses before it has measured anything. */
        const val GENERIC_FOV_DEG = 76.0

        /**
         * What could be known without measuring any AURA: the field of view guessed, the centre in the middle, no
         * distortion, and the camera at the head's centre with its axes turned to the head's. For trying, on a device whose
         * values are the model's, whether aligning by finger alone gets from nothing to a good fit.
         */
        fun generic(): CameraCalibration {
            val f = MODEL_WIDTH / 2.0 / tan(Math.toRadians(GENERIC_FOV_DEG / 2))
            return CameraCalibration(MODEL_WIDTH, MODEL_HEIGHT, f, f, MODEL_WIDTH / 2.0, MODEL_HEIGHT / 2.0, DoubleArray(5),
                Rigid(MODEL_CAMERA_TO_HEAD.rotation.copyOf(), DoubleArray(3)), isModelLens = true,
                headSource = GENERIC_SOURCE, isGenericStart = true)
        }

        /**
         * Reads both from AuraCalib, taking the model's for what it has not measured (said through [note]; with AuraCalib
         * not installed, the provider is missing and nothing is measured); null, said through [problem], when reading
         * fails or its values are wrong: a provider that failed once is not taken as "not measured", or the model's
         * values would quietly replace the measured ones.
         */
        fun read(context: Context, note: (String) -> Unit, problem: (String) -> Unit): CameraCalibration? {
            val resolver = context.contentResolver
            val lens = runCatching {
                resolver.query(Uri.parse("content://$AUTHORITY/camera"), null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    fun d(name: String) = c.getDouble(c.getColumnIndexOrThrow(name))
                    val size = c.getInt(c.getColumnIndexOrThrow("width")) to c.getInt(c.getColumnIndexOrThrow("height"))
                    Triple(size, LENS_COLUMNS.map(::d), DISTORTION_COLUMNS.map(::d).toDoubleArray())
                }
            }.getOrElse { e -> problem("AuraCalib のレンズを読めない（もう一度 Follow puck を押す）: $e"); return null }
            val head = runCatching {
                resolver.query(Uri.parse("content://$AUTHORITY/head"), null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    Rigid.fromRows(HEAD_COLUMNS.map { c.getDouble(c.getColumnIndexOrThrow(it)) })
                }
            }.getOrElse { e -> problem("AuraCalib の目とカメラの位置合わせを読めない（もう一度 Follow puck を押す）: $e"); return null }
            if (lens == null) note("レンズは機種の既定値を使う（AuraCalib で校正していない）。焦点距離は指で合わせると直る")
            if (head == null) note("カメラの位置は機種の既定値から始める（AuraCalib で位置合わせをしていない）。指で合わせると決まる")
            val (size, k, distortion) = lens ?: Triple(MODEL_WIDTH to MODEL_HEIGHT, MODEL_LENS, MODEL_DISTORTION)
            if (distortion.any { !it.isFinite() } || k.any { !it.isFinite() || it <= 0 }) {
                problem("AuraCalib のレンズの値がおかしい")
                return null
            }
            return CameraCalibration(size.first, size.second, k[0], k[1], k[2], k[3], distortion,
                head ?: MODEL_CAMERA_TO_HEAD, isModelLens = lens == null,
                headSource = if (head == null) "機種の既定値" else "AuraCalib")
        }
    }
}
