package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FingerCursorTest {

    /** The face 40 cm before the head, facing it (its z, into the puck, points away from the head). */
    private val faceToHead = Rigid(
        doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0),
        doubleArrayOf(0.0, 0.0, -0.4),
    )

    /** A fingertip joint at [xMm], [yMm] on the face, its surface [aboveMm] over the film. */
    private fun tip(xMm: Double, yMm: Double, aboveMm: Double): DoubleArray =
        faceToHead.apply(doubleArrayOf(xMm / 1000, yMm / 1000, -(aboveMm / 1000 + FingerTouch.FINGER_RADIUS_M)))

    @Test
    fun `a finger touching the face is placed where it touches`() {
        val at = FingerCursor.onFace(listOf(tip(10.0, -30.0, 0.0)), faceToHead)
        assertNotNull(at)
        assertEquals(10.0, at!!.xMm, 1e-9)
        assertEquals(-30.0, at.yMm, 1e-9)
        assertEquals(0.0, at.aboveMm, 1e-9)
    }

    @Test
    fun `a finger high above or off the face gives no cursor`() {
        assertNull(FingerCursor.onFace(listOf(tip(0.0, 0.0, FingerCursor.MAX_ABOVE_MM + 5)), faceToHead))
        assertNull(FingerCursor.onFace(listOf(tip(PuckFilm.FACE_WIDTH_MM / 2 + FingerCursor.MARGIN_MM + 5, 0.0, 0.0)), faceToHead))
        assertNull(FingerCursor.onFace(emptyList(), faceToHead))
    }

    @Test
    fun `of two fingertips the one nearer the film is taken`() {
        val at = FingerCursor.onFace(listOf(tip(-20.0, 0.0, 20.0), tip(15.0, 40.0, 2.0)), faceToHead)
        assertEquals(15.0, at!!.xMm, 1e-9)
    }

    @Test
    fun `the hand whose palm is behind the film holds the puck and is left out`() {
        val behind = faceToHead.apply(doubleArrayOf(0.0, 0.03, 0.02))
        val above = faceToHead.apply(doubleArrayOf(0.0, 0.03, -0.06))
        val holding = tip(-28.0, 10.0, -3.0) to behind
        val pointing = tip(12.0, -20.0, 5.0) to above
        assertNull(FingerCursor.onFaceOfHands(listOf(holding), faceToHead))
        assertEquals(12.0, FingerCursor.onFaceOfHands(listOf(holding, pointing), faceToHead)!!.xMm, 1e-9)
    }

    @Test
    fun `a hand whose palm is unseen or near the film gives no cursor`() {
        assertNull(FingerCursor.onFaceOfHands(listOf(tip(0.0, 0.0, 0.0) to null), faceToHead))
        val low = faceToHead.apply(doubleArrayOf(0.0, 0.0, -(FingerCursor.PALM_MIN_ABOVE_M - 0.005)))
        assertNull(FingerCursor.onFaceOfHands(listOf(tip(0.0, 0.0, 0.0) to low), faceToHead))
    }

    @Test
    fun `a fingertip pressing into the film presses and lifting releases, not on the shake between`() {
        val press = FingerCursor.Press()
        assertEquals(false, press.update(10.0))
        assertEquals(false, press.update(0.0))
        assertEquals(true, press.update(-8.0))
        assertEquals(true, press.isDown)
        assertEquals(false, press.update(-4.0)) // the shake of a finger held on the film
        assertEquals(true, press.update(9.0))
        assertEquals(false, press.isDown)
        press.update(-8.0)
        assertEquals(false, press.update(null))
        assertEquals(false, press.update(-6.0))
        assertEquals(true, press.isDown)
        assertEquals(true, press.update(FingerCursor.RELEASE_ABOVE_MM))
        assertEquals(false, press.isDown)
    }

    @Test
    fun `a finger that comes back low is not pressing until it comes down`() {
        val press = FingerCursor.Press()
        assertEquals(false, press.update(-7.0))
        assertEquals(false, press.update(-9.0))
        assertEquals(true, press.update(-13.0))
    }

    @Test
    fun `a finger read deep lifts by its rise and presses again by its drop`() {
        val press = FingerCursor.Press()
        press.update(0.0)
        assertEquals(true, press.update(-15.0))
        assertEquals(false, press.update(-19.0))
        assertEquals(false, press.update(-14.0)) // the tracking's shake
        assertEquals(true, press.update(-12.0)) // lifted, though never read above the film
        assertEquals(false, press.isDown)
        assertEquals(false, press.update(-15.0)) // not down by enough yet
        assertEquals(false, press.update(-9.0))
        assertEquals(true, press.update(-14.5))
        assertEquals(true, press.isDown)
    }

    @Test
    fun `on a pattern film a light touch presses, again and again, and hovering or its shake does not`() {
        val press = FingerCursor.Press(FingerCursor.Press.Limits.PATTERN)
        press.update(12.0)
        assertEquals(false, press.update(2.0)) // hovering just over a key
        assertEquals(true, press.update(-1.0))
        assertEquals(false, press.update(1.5)) // the shake of a finger held there
        assertEquals(true, press.update(4.0))
        assertEquals(true, press.update(-0.5))
        assertEquals(true, press.isDown)
    }

    @Test
    fun `an approach that turns away without pressing is told once, with its lowest`() {
        val press = FingerCursor.Press(FingerCursor.Press.Limits.PATTERN)
        press.update(15.0)
        press.update(2.0)
        press.update(3.0)
        assertEquals(null, press.missedMm)
        press.update(7.0)
        assertEquals(2.0, press.missedMm!!, 0.0)
        press.update(8.0)
        assertEquals(null, press.missedMm)
    }

    @Test
    fun `a finger lifting from a press is no missed approach`() {
        val press = FingerCursor.Press(FingerCursor.Press.Limits.PATTERN)
        press.update(12.0)
        assertEquals(true, press.update(-1.0))
        assertEquals(true, press.update(3.6))
        press.update(3.8)
        press.update(10.0)
        assertEquals(null, press.missedMm)
    }

    @Test
    fun `the face maps onto the screen's pixels by its width`() {
        val (x, y) = FingerCursor.toPx(FingerCursor.OnFace(0.0, 0.0, 0.0), 540, 1220)
        assertEquals(270f, x, 1e-3f)
        assertEquals(610f, y, 1e-3f)
        val (right, _) = FingerCursor.toPx(FingerCursor.OnFace(PuckFilm.FACE_WIDTH_MM / 2, 0.0, 0.0), 540, 1220)
        assertEquals(539f, right, 1e-3f)
    }
}
