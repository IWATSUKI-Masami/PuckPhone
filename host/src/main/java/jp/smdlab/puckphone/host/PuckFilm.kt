package jp.smdlab.puckphone.host

/**
 * The ArUco markers on the film over the puck's trackpad face (tools/make_puck_film.py), in mm from
 * the face's centre: x to the right, y down (with the film's "TOP" up), z into the puck.
 * Markers are one module (a sixth of their size) apart, the tiling centred on the face.
 */
object PuckFilm {

    /** The trackpad face, which the puck screen covers (the film's outline that fits it). */
    const val FACE_WIDTH_MM = 58.0
    const val FACE_HEIGHT_MM = 131.0
    /** The back film's smallest outline (60 x 133 mm). */
    const val BACK_WIDTH_MM = 60.0

    /**
     * columns x rows markers of [sizeMm], ids from [firstId], left to right and top to bottom, centred on a face
     * [faceWidthMm] wide (the puck screen is scaled to it).
     */
    class Tiling(val columns: Int, val rows: Int, val sizeMm: Double, val firstId: Int, val faceWidthMm: Double) {
        val gapMm = sizeMm / MODULES
        val widthMm = columns * sizeMm + (columns - 1) * gapMm
        val heightMm = rows * sizeMm + (rows - 1) * gapMm
        val ids = firstId until firstId + columns * rows
    }

    /** The main film (2 x 5 of 21 mm) and the one with more, smaller markers (3 x 7 of 15 mm, the one tracked best). */
    val MAIN = Tiling(columns = 2, rows = 5, sizeMm = 21.0, firstId = 24, faceWidthMm = FACE_WIDTH_MM)
    val MANY = Tiling(columns = 3, rows = 7, sizeMm = 15.0, firstId = 50, faceWidthMm = FACE_WIDTH_MM)
    /** The back film (2 x 4 of 24 mm): held toward the eyes, the screen lies on the back face instead. */
    val BACK = Tiling(columns = 2, rows = 4, sizeMm = 24.0, firstId = 80, faceWidthMm = BACK_WIDTH_MM)
    val TILINGS = listOf(MAIN, MANY, BACK)
    /**
     * A folio case's cover, inside (2 x 4 of 24 mm, tools/make_puck_film.py folio): not the puck's, so not in
     * [TILINGS]; its pose against the puck's gives the opening angle.
     */
    val COVER = Tiling(columns = 2, rows = 4, sizeMm = 24.0, firstId = 88, faceWidthMm = BACK_WIDTH_MM)

    /**
     * The marker [id]'s four corners on the face, in ArUco's order (top left, top right, bottom right,
     * bottom left), each as (x, y) mm, from the centre of the face it is on; null for an id on no film of the puck.
     */
    fun corners(id: Int): List<Pair<Double, Double>>? = tilingOf(id)?.let { cornersOn(it, id) }

    /** As [corners], for the folio cover's markers, from the cover film's centre. */
    fun coverCorners(id: Int): List<Pair<Double, Double>>? = if (id in COVER.ids) cornersOn(COVER, id) else null

    private fun cornersOn(tiling: Tiling, id: Int): List<Pair<Double, Double>> {
        val index = id - tiling.firstId
        val row = index / tiling.columns
        val column = index % tiling.columns
        val left = -tiling.widthMm / 2 + column * (tiling.sizeMm + tiling.gapMm)
        val top = -tiling.heightMm / 2 + row * (tiling.sizeMm + tiling.gapMm)
        val s = tiling.sizeMm
        return listOf(left to top, left + s to top, left + s to top + s, left to top + s)
    }

    /**
     * The touch points of the film's page 3 (the 15 mm film with five markers replaced by numbered targets),
     * in the order to touch them: each target's cross is at its marker's centre.
     */
    val TOUCH_POINT_IDS = listOf(50, 52, 60, 68, 70)

    /** A marker's centre in mm from the face's centre (x right, y down); null if it is on no film. */
    fun centre(id: Int): Pair<Double, Double>? = corners(id)?.let { c -> c.sumOf { it.first } / c.size to c.sumOf { it.second } / c.size }

    /** The film the marker [id] is on, or null. */
    fun tilingOf(id: Int): Tiling? = TILINGS.firstOrNull { id in it.ids }

    /** 4 x 4 bits and a one-module black border. */
    private const val MODULES = 6
}
