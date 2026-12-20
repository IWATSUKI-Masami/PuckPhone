package jp.smdlab.puckphone.host

import android.content.Context
import android.net.Uri

/**
 * The glasses' camera as AuraCalib measured it (its ContentProvider): the lens, and where the camera
 * is on the head. Both are needed to put a thing the camera tracks where it really is.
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
) {
    companion object {
        private const val AUTHORITY = "jp.smdlab.auracalib.lens"
        private val LENS_COLUMNS = listOf("fx", "fy", "cx", "cy")
        private val DISTORTION_COLUMNS = listOf("k1", "k2", "p1", "p2", "k3")
        private val HEAD_COLUMNS = (0 until 3).flatMap { r -> (0 until 4).map { c -> "m$r$c" } }

        /** Reads both from AuraCalib; on failure, says what is missing through [problem] and returns null. */
        fun read(context: Context, problem: (String) -> Unit): CameraCalibration? {
            val resolver = context.contentResolver
            val lens = runCatching {
                resolver.query(Uri.parse("content://$AUTHORITY/camera"), null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    fun d(name: String) = c.getDouble(c.getColumnIndexOrThrow(name))
                    val size = c.getInt(c.getColumnIndexOrThrow("width")) to c.getInt(c.getColumnIndexOrThrow("height"))
                    Triple(size, LENS_COLUMNS.map(::d), DISTORTION_COLUMNS.map(::d).toDoubleArray())
                }
            }.getOrElse { e -> problem("AuraCalib を読めない（入っているか）: $e"); return null }
                ?: run { problem("AuraCalib でレンズを校正していない"); return null }
            val head = runCatching {
                resolver.query(Uri.parse("content://$AUTHORITY/head"), null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    Rigid.fromRows(HEAD_COLUMNS.map { c.getDouble(c.getColumnIndexOrThrow(it)) })
                }
            }.getOrElse { e -> problem("目とカメラの位置合わせを読めない: $e"); return null }
                ?: run { problem("AuraCalib で目とカメラの位置合わせをしていない"); return null }
            val (size, k, distortion) = lens
            if (distortion.any { !it.isFinite() } || k.any { !it.isFinite() || it <= 0 }) {
                problem("レンズの値がおかしい")
                return null
            }
            return CameraCalibration(size.first, size.second, k[0], k[1], k[2], k[3], distortion, head)
        }
    }
}
