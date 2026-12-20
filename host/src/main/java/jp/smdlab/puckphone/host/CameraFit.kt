package jp.smdlab.puckphone.host

import kotlin.math.sqrt

/**
 * The camera on the head, and how far off the lens's focal length is, from points seen both ways: where the
 * camera (through [cameraToHead] in use) put each target, and where the fingertip touching it was, in the head's axes.
 *
 * A focal length off by a factor (1 + e) puts a small thing seen by the camera (1 + e) times as far, at the same place
 * across: its point (x, y, z) in the camera's axes becomes about (x, y, (1 + e) z). (About: PnP moves the whole puck,
 * so its own depth, some centimetres when tilted, is not stretched; the error is a little of that.) So the camera's points are
 * scaled by [depthScale] = 1 / (1 + e) along the camera's z before the rigid fit (Horn's), and the scale that fits best
 * is searched for; the focal lengths are then to be multiplied by it. Targets at several distances are needed to tell it.
 */
object CameraFit {

    /** [cameraToHead]: the camera on the head; [depthScale]: the factor for the focal lengths (1 when not fitted). */
    class Result(val cameraToHead: Rigid, val depthScale: Double, val rmsM: Double)

    /**
     * [tracked]: the targets where the camera put them with [cameraToHead]; [touched]: where the finger was; both in the
     * head's axes. With [fitDepthScale] false, only the camera's place is fitted. Null when the points do not fix it.
     */
    fun fit(cameraToHead: Rigid, tracked: List<DoubleArray>, touched: List<DoubleArray>, fitDepthScale: Boolean): Result? {
        require(tracked.size == touched.size) { "the two sets differ in size" }
        val headToCamera = cameraToHead.inverse()
        val inCamera = tracked.map(headToCamera::apply)
        if (!fitDepthScale) return fitAt(1.0, cameraToHead, inCamera, touched)
        // Golden-section search: the leftover distance has one minimum over a small range of scales
        var lo = MIN_SCALE
        var hi = MAX_SCALE
        var a = hi - GOLDEN * (hi - lo)
        var b = lo + GOLDEN * (hi - lo)
        var fa = fitAt(a, cameraToHead, inCamera, touched)?.rmsM ?: return null
        var fb = fitAt(b, cameraToHead, inCamera, touched)?.rmsM ?: return null
        while (hi - lo > SCALE_TOLERANCE) {
            if (fa <= fb) {
                hi = b
                b = a
                fb = fa
                a = hi - GOLDEN * (hi - lo)
                fa = fitAt(a, cameraToHead, inCamera, touched)?.rmsM ?: return null
            } else {
                lo = a
                a = b
                fa = fb
                b = lo + GOLDEN * (hi - lo)
                fb = fitAt(b, cameraToHead, inCamera, touched)?.rmsM ?: return null
            }
        }
        return fitAt((lo + hi) / 2, cameraToHead, inCamera, touched)
    }

    /** The scale is at the end of the range searched: the true one may lie beyond it, or the points do not tell it. */
    fun isAtEdge(scale: Double): Boolean = scale - MIN_SCALE < EDGE || MAX_SCALE - scale < EDGE

    private fun fitAt(scale: Double, cameraToHead: Rigid, inCamera: List<DoubleArray>, touched: List<DoubleArray>): Result? {
        val scaled = inCamera.map { p -> cameraToHead.apply(doubleArrayOf(p[0], p[1], p[2] * scale)) }
        val fit = PointFit.rigid(scaled, touched) ?: return null
        return Result(fit.rigid * cameraToHead, scale, fit.rmsM)
    }

    /** Focal lengths off by more than this much are not a lens's spread but a mistake. */
    const val MIN_SCALE = 0.85
    const val MAX_SCALE = 1.15
    private const val EDGE = 0.005
    private const val SCALE_TOLERANCE = 1e-4
    private val GOLDEN = (sqrt(5.0) - 1) / 2
}
