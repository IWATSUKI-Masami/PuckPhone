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
    fun onFace(tips: List<DoubleArray>, faceToHead: Rigid, fingerRadiusM: Double = FingerTouch.FINGER_RADIUS_M): OnFace? =
        onFaceAll(tips, faceToHead, fingerRadiusM).asSequence()
            .filter(::isNear)
            .minByOrNull { kotlin.math.abs(it.aboveMm) }

    /**
     * As [onFace] for hands given as (fingertip, palm) in the head's axes, leaving out the hand holding the puck:
     * its palm is behind the film (about 2 cm), a pointing hand's well above it (about 6 cm). A hand whose palm is
     * not seen is left out too, as it may be the holding one.
     */
    fun onFaceOfHands(hands: List<Pair<DoubleArray, DoubleArray?>>, faceToHead: Rigid): OnFace? {
        val headToFace = faceToHead.inverse()
        // The face's z points into the puck: above the film is negative z
        val pointing = hands.filter { (_, palm) -> palm != null && -headToFace.apply(palm)[2] >= PALM_MIN_ABOVE_M }
        return onFace(pointing.map { it.first }, faceToHead)
    }

    /**
     * The thumb of a hand holding the puck (its palm not seen or under [PALM_MIN_ABOVE_M]) that presses the pad: of
     * those on the face, the one deepest into it. Hands are (thumb tip, palm) in the head's axes. Holding the puck
     * sideways, both thumbs lie on the pad; the pad's click tells when, and this tells where. Only while both hands
     * hold it with their thumbs on the face: held in one hand, the pad is for the other hand's fingers.
     */
    fun pressingThumb(hands: List<Pair<DoubleArray, DoubleArray?>>, faceToHead: Rigid): OnFace? {
        val headToFace = faceToHead.inverse()
        val holding = hands.filter { (_, palm) -> palm == null || -headToFace.apply(palm)[2] < PALM_MIN_ABOVE_M }
        val thumbs = onFaceAll(holding.map { it.first }, faceToHead).filter(::isNear)
        return if (thumbs.size < 2) null else thumbs.minByOrNull { it.aboveMm }
    }

    private fun isNear(it: OnFace): Boolean =
        it.aboveMm in MIN_ABOVE_MM..MAX_ABOVE_MM &&
            kotlin.math.abs(it.xMm) <= HALF_WIDTH_MM + MARGIN_MM && kotlin.math.abs(it.yMm) <= HALF_HEIGHT_MM + MARGIN_MM

    /** Every fingertip in the face's axes, wherever it is (for the log). */
    fun onFaceAll(tips: List<DoubleArray>, faceToHead: Rigid, fingerRadiusM: Double = FingerTouch.FINGER_RADIUS_M): List<OnFace> {
        val headToFace = faceToHead.inverse()
        // The face's z points into the puck: above the film is negative z
        return tips.map { headToFace.apply(it) }
            .map { p -> OnFace(p[0] * MM_PER_M, p[1] * MM_PER_M, (-p[2] - fingerRadiusM) * MM_PER_M) }
    }

    /** [onFace] in the puck screen's pixels ([widthPx] spans the face's width), kept on the screen. */
    fun toPx(at: OnFace, widthPx: Int, heightPx: Int): Pair<Float, Float> {
        val pxPerMm = widthPx / PuckFilm.FACE_WIDTH_MM
        val x = (widthPx / 2.0 + at.xMm * pxPerMm).coerceIn(0.0, widthPx - 1.0)
        val y = (heightPx / 2.0 + at.yMm * pxPerMm).coerceIn(0.0, heightPx - 1.0)
        return x.toFloat() to y.toFloat()
    }

    /**
     * A press by the fingertip itself: the pad's clicks reach the puck screen only while the system pointer is over
     * it, which it seldom is (the pad moves it far), so the finger coming down onto the film presses and lifting it
     * releases, with a gap between the two heights against the hand tracking's shake.
     */
    class Press(private val downBelowMm: Double = PRESS_BELOW_MM, private val upAboveMm: Double = RELEASE_ABOVE_MM) {
        var isDown = false
            private set

        /** Lifted, whatever was seen: the finger is lost. */
        fun reset() {
            isDown = false
        }

        /** The fingertip's height over the film now (null: no finger over the face); true when [isDown] changed. */
        fun update(aboveMm: Double?): Boolean {
            // No finger seen (hidden, or read too deep) keeps the state: it must be seen lifted to press again
            val down = when {
                aboveMm == null -> isDown
                isDown -> aboveMm < upAboveMm
                else -> aboveMm < downBelowMm
            }
            if (down == isDown) return false
            isDown = down
            return true
        }
    }

    /** A fingertip read this far into the puck is touching (a touching one reads 1 to 13 mm in). */
    const val PRESS_BELOW_MM = -4.0
    /** And lifted once read this far above the film. */
    const val RELEASE_ABOVE_MM = 6.0

    private const val MM_PER_M = 1000.0
    private const val HALF_WIDTH_MM = PuckFilm.FACE_WIDTH_MM / 2
    private const val HALF_HEIGHT_MM = PuckFilm.FACE_HEIGHT_MM / 2
    /**
     * A finger this far past the face's edge still points at it (the tracking is a few mm off); small, as the
     * fingers of the hand holding the puck lie along its edges.
     */
    const val MARGIN_MM = 4.0
    /** Higher than this over the film, the finger is not about to touch: no cursor. */
    const val MAX_ABOVE_MM = 30.0
    /**
     * Below the film by this much still counts: the tracking puts a touching finger up to about 30 mm into the puck
     * when pressed hard (the holding hand is left out by its palm instead).
     */
    const val MIN_ABOVE_MM = -35.0
    /** A pointing hand's palm is at least this far above the film; a lower one is the hand holding the puck. */
    const val PALM_MIN_ABOVE_M = 0.02
}
