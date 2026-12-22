package jp.smdlab.puckphone.host

import org.opencv.calib3d.Calib3d
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint2f
import org.opencv.core.MatOfPoint3f
import org.opencv.core.Point
import org.opencv.core.Point3
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect

/**
 * Finds the puck in a grey camera frame by the ArUco film on its face ([PuckFilm]) and solves its pose
 * from every marker corner in view, as one board. On the camera thread only; [close] when done.
 */
class PuckTracker(private val lens: CameraCalibration) {

    /**
     * The face in the camera (face axes as [PuckFilm]'s, metres), the face's width, how many markers it was
     * solved from, and how far their corners lie from where the pose puts them (px, root mean square).
     * [otherToCamera]: the plane's other pose, tipped the other way, when the corners fit it about as well (few markers,
     * or far away); null when the pose is certain. [onBack]: the film seen is the back's.
     */
    class Found(
        val faceToCamera: Rigid,
        val faceWidthMm: Double,
        val markers: Int,
        val rmsPx: Double,
        val coverToCamera: Rigid? = null,
        val otherToCamera: Rigid? = null,
        val onBack: Boolean = false,
    )

    /** A film's pose, its error, from how many markers, and the plane's other pose when it fits about as well. */
    private class Posed(val pose: Rigid, val rmsPx: Double, val markers: Int, val other: Rigid?)

    /** The ids of every marker in the last frame, the film's or not (to tell "nothing seen" from "other markers"). */
    @Volatile var lastIds: List<Int> = emptyList()
        private set

    private val detector = ArucoDetector(
        Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_100),
        DetectorParameters().apply { set_cornerRefinementMethod(Objdetect.CORNER_REFINE_SUBPIX) },
    )
    private val image = Mat()
    private val cameraMatrix = Mat(3, 3, CvType.CV_64F).apply {
        put(0, 0, lens.fx, 0.0, lens.cx, 0.0, lens.fy, lens.cy, 0.0, 0.0, 1.0)
    }
    private val distortion = MatOfDouble(*lens.distortion)

    fun find(pixels: ByteArray): Found? {
        if (image.rows() != lens.height || image.cols() != lens.width) image.create(lens.height, lens.width, CvType.CV_8UC1)
        image.put(0, 0, pixels)
        val corners = ArrayList<Mat>()
        val ids = Mat()
        try {
            detector.detectMarkers(image, corners, ids)
            val all = (0 until ids.rows()).map { ids.get(it, 0)[0].toInt() }
            lastIds = all
            // An id seen twice is a misreading: neither is used
            val once = all.groupingBy { it }.eachCount().filterValues { it == 1 }.keys
            // One film at a time (the face or the back): the one with the most markers in view
            val tiling = all.filter { it in once }.mapNotNull(PuckFilm::tilingOf).groupingBy { it }.eachCount()
                .maxByOrNull { it.value }?.key ?: return null
            val face = posed(all, once, corners) { id -> if (PuckFilm.tilingOf(id) === tiling) PuckFilm.corners(id) else null }
                ?: return null
            // A folio case's cover, when its film is in view too
            val cover = posed(all, once, corners, PuckFilm::coverCorners)?.takeIf { it.markers >= MIN_COVER_MARKERS }
            return Found(face.pose, tiling.faceWidthMm, face.markers, face.rmsPx, cover?.pose, face.other, tiling === PuckFilm.BACK)
        } finally {
            (corners + ids).forEach { it.release() }
        }
    }

    /**
     * A film's pose from the markers [onFilm] places (null: not on it), seen once each; null with too few markers or
     * too far off.
     */
    private fun posed(
        all: List<Int>, once: Set<Int>, corners: List<Mat>, onFilm: (Int) -> List<Pair<Double, Double>>?,
    ): Posed? {
        val onFace = ArrayList<Point3>()
        val seen = ArrayList<Point>()
        var markers = 0
        for ((i, id) in all.withIndex()) {
            if (id !in once) continue
            val place = onFilm(id) ?: continue
            markers++
            place.forEach { (x, y) -> onFace += Point3(x, y, 0.0) }
            val c = corners[i]
            for (k in 0 until CORNERS) c.get(0, k).let { seen += Point(it[0], it[1]) }
        }
        if (markers < MIN_MARKERS) return null
        val poses = solve(onFace, seen)
        val (pose, rms) = poses.firstOrNull() ?: return null
        if (rms > MAX_RMS_PX) return null
        val other = poses.getOrNull(1)?.takeIf { (_, otherRms) -> otherRms <= MAX_RMS_PX && otherRms <= rms * AS_GOOD + AS_GOOD_PX }
            ?.first?.takeIf { it.differenceTo(pose)[1] > MIN_APART_DEG }
        return Posed(pose, rms, markers, other)
    }

    fun close() {
        listOf(image, cameraMatrix, distortion).forEach { it.release() }
    }

    /** The face's poses by the corners (the plane's two, IPPE, each refined) and their errors in px, the better first. */
    private fun solve(onFace: List<Point3>, seen: List<Point>): List<Pair<Rigid, Double>> {
        val objects = MatOfPoint3f(*onFace.toTypedArray())
        val images = MatOfPoint2f(*seen.toTypedArray())
        val rvecs = ArrayList<Mat>()
        val tvecs = ArrayList<Mat>()
        val errors = Mat()
        val noGuess = Mat()
        try {
            val found = Calib3d.solvePnPGeneric(objects, images, cameraMatrix, distortion, rvecs, tvecs, false,
                Calib3d.SOLVEPNP_IPPE, noGuess, noGuess, errors)
            return (0 until found).mapNotNull { refined(objects, images, seen, rvecs[it], tvecs[it]) }.sortedBy { it.second }
        } finally {
            (rvecs + tvecs + listOf(objects, images, errors, noGuess)).forEach { it.release() }
        }
    }

    /** One pose refined, in metres, and its error in px; null when it is no pose before the camera. */
    private fun refined(objects: MatOfPoint3f, images: MatOfPoint2f, seen: List<Point>, rvec: Mat, tvec: Mat): Pair<Rigid, Double>? {
        val rotation = Mat()
        val projected = MatOfPoint2f()
        try {
            Calib3d.solvePnPRefineLM(objects, images, cameraMatrix, distortion, rvec, tvec)
            Calib3d.Rodrigues(rvec, rotation)
            val r = DoubleArray(9) { rotation.get(it / 3, it % 3)[0] }
            val t = DoubleArray(3) { tvec.get(it, 0)[0] / MM_PER_M }
            if ((r + t).any { !it.isFinite() } || t[2] <= 0) return null
            Calib3d.projectPoints(objects, rvec, tvec, cameraMatrix, distortion, projected)
            val back = projected.toArray()
            val rms = kotlin.math.sqrt(seen.indices.sumOf { i ->
                val dx = back[i].x - seen[i].x
                val dy = back[i].y - seen[i].y
                dx * dx + dy * dy
            } / seen.size)
            return Rigid(r, t) to rms
        } finally {
            rotation.release()
            projected.release()
        }
    }

    private companion object {
        const val CORNERS = 4
        /** One marker's four corners give a pose, but one misread marker would then move the screen: two at least. */
        const val MIN_MARKERS = 2
        /** The cover's angle comes from its pose alone, and two markers may give the plane's flipped pose: three. */
        const val MIN_COVER_MARKERS = 3
        /** Corners further than this from the pose's: a misreading, not the puck. */
        const val MAX_RMS_PX = 3.0
        /** The plane's other pose is about as good up to this many times the error, and this much more (px). */
        const val AS_GOOD = 2.0
        const val AS_GOOD_PX = 0.2
        /** Closer than this, the two poses are one. */
        const val MIN_APART_DEG = 5.0
        const val MM_PER_M = 1000.0
    }
}
