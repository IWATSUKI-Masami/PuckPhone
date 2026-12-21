package jp.smdlab.puckphone.host

/**
 * Where a fingertip is over the puck's face, for the puck screen's cursor: the AURA trackpad moves a mouse pointer
 * by how far the finger slides (and by a lot), not to where it is, so the cursor is put where the hand tracking sees
 * the finger instead. Plain Kotlin.
 */
object FingerCursor {

    /** A fingertip over the face: [xMm], [yMm] from the face's centre (x right, y down); [aboveMm] over the film. */
    data class OnFace(val xMm: Double, val yMm: Double, val aboveMm: Double)

    /**
     * The fingertip (in the head's axes, as [tips]) nearest the film that is over the face, or within [MARGIN_MM]
     * of its edge, and no higher than [MAX_ABOVE_MM] above it; null when none is. The tip joint lies inside the
     * finger, [fingerRadiusM] above where it touches.
     */
    fun onFace(tips: List<DoubleArray>, faceToHead: Rigid, fingerRadiusM: Double = FingerTouch.FINGER_RADIUS_M): OnFace? {
        val headToFace = faceToHead.inverse()
        return tips.asSequence()
            .map { headToFace.apply(it) }
            // The face's z points into the puck: above the film is negative z
            .map { p -> OnFace(p[0] * MM_PER_M, p[1] * MM_PER_M, (-p[2] - fingerRadiusM) * MM_PER_M) }
            .filter { it.aboveMm in MIN_ABOVE_MM..MAX_ABOVE_MM }
            .filter { kotlin.math.abs(it.xMm) <= HALF_WIDTH_MM + MARGIN_MM && kotlin.math.abs(it.yMm) <= HALF_HEIGHT_MM + MARGIN_MM }
            .minByOrNull { kotlin.math.abs(it.aboveMm) }
    }

    /** [onFace] in the puck screen's pixels ([widthPx] spans the face's width), kept on the screen. */
    fun toPx(at: OnFace, widthPx: Int, heightPx: Int): Pair<Float, Float> {
        val pxPerMm = widthPx / PuckFilm.FACE_WIDTH_MM
        val x = (widthPx / 2.0 + at.xMm * pxPerMm).coerceIn(0.0, widthPx - 1.0)
        val y = (heightPx / 2.0 + at.yMm * pxPerMm).coerceIn(0.0, heightPx - 1.0)
        return x.toFloat() to y.toFloat()
    }

    private const val MM_PER_M = 1000.0
    private const val HALF_WIDTH_MM = PuckFilm.FACE_WIDTH_MM / 2
    private const val HALF_HEIGHT_MM = PuckFilm.FACE_HEIGHT_MM / 2
    /** A finger this far past the face's edge still points at it (the tracking is a few mm off). */
    const val MARGIN_MM = 8.0
    /** Higher than this over the film, the finger is not about to touch: no cursor. */
    const val MAX_ABOVE_MM = 30.0
    /** Below the film by this much still counts (the tracking puts a touching finger a little into the puck). */
    const val MIN_ABOVE_MM = -20.0
}
