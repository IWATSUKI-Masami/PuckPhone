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
     */
    class Found(val faceToCamera: Rigid, val faceWidthMm: Double, val markers: Int, val rmsPx: Double, val coverToCamera: Rigid? = null)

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
            val cover = posed(all, once, corners, PuckFilm::coverCorners)?.takeIf { it.third >= MIN_COVER_MARKERS }
            return Found(face.first, tiling.faceWidthMm, face.third, face.second, cover?.first)
        } finally {
            (corners + ids).forEach { it.release() }
        }
    }

    /**
     * A film's pose from the markers [onFilm] places (null: not on it), seen once each: the pose, its error (px) and
     * how many markers; null with too few or too far off.
     */
    private fun posed(
        all: List<Int>, once: Set<Int>, corners: List<Mat>, onFilm: (Int) -> List<Pair<Double, Double>>?,
    ): Triple<Rigid, Double, Int>? {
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
        val (pose, rms) = solve(onFace, seen) ?: return null
        return if (rms > MAX_RMS_PX) null else Triple(pose, rms, markers)
    }

    fun close() {
        listOf(image, cameraMatrix, distortion).forEach { it.release() }
    }

    /** The face's pose by the corners (the better of the plane's two poses, IPPE, refined), and its error in px. */
    private fun solve(onFace: List<Point3>, seen: List<Point>): Pair<Rigid, Double>? {
        val objects = MatOfPoint3f(*onFace.toTypedArray())
        val images = MatOfPoint2f(*seen.toTypedArray())
        val rvecs = ArrayList<Mat>()
        val tvecs = ArrayList<Mat>()
        val errors = Mat()
        val noGuess = Mat()
        val rotation = Mat()
        val projected = MatOfPoint2f()
        try {
            val found = Calib3d.solvePnPGeneric(objects, images, cameraMatrix, distortion, rvecs, tvecs, false,
                Calib3d.SOLVEPNP_IPPE, noGuess, noGuess, errors)
            if (found < 1) return null
            Calib3d.solvePnPRefineLM(objects, images, cameraMatrix, distortion, rvecs[0], tvecs[0])
            Calib3d.Rodrigues(rvecs[0], rotation)
            val r = DoubleArray(9) { rotation.get(it / 3, it % 3)[0] }
            val t = DoubleArray(3) { tvecs[0].get(it, 0)[0] / MM_PER_M }
            if ((r + t).any { !it.isFinite() } || t[2] <= 0) return null
            Calib3d.projectPoints(objects, rvecs[0], tvecs[0], cameraMatrix, distortion, projected)
            val back = projected.toArray()
            val rms = kotlin.math.sqrt(seen.indices.sumOf { i ->
                val dx = back[i].x - seen[i].x
                val dy = back[i].y - seen[i].y
                dx * dx + dy * dy
            } / seen.size)
            return Rigid(r, t) to rms
        } finally {
            (rvecs + tvecs + listOf(objects, images, errors, noGuess, rotation, projected)).forEach { it.release() }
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
        const val MM_PER_M = 1000.0
    }
}
