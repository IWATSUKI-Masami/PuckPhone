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

    /** A palm [aboveMm] over the film (negative: behind it). */
    private fun palm(aboveMm: Double): DoubleArray = faceToHead.apply(doubleArrayOf(0.0, 0.0, -aboveMm / 1000))

    @Test
    fun `of the holding hands' thumbs the one pressed deepest is taken`() {
        val left = tip(17.0, 50.0, 3.0) to palm(-30.0)
        val right = tip(17.0, -50.0, -6.0) to null
        val at = FingerCursor.pressingThumb(listOf(left, right), faceToHead)
        assertEquals(-50.0, at!!.yMm, 1e-9)
    }

    @Test
    fun `held in one hand, its thumb does not take the pad's clicks`() {
        val holding = tip(17.0, 50.0, -6.0) to palm(-30.0)
        assertNull(FingerCursor.pressingThumb(listOf(holding), faceToHead))
    }

    @Test
    fun `a thumb off the face or far above it does not count`() {
        val onFace = tip(17.0, 50.0, -6.0) to palm(-30.0)
        val off = tip(17.0, PuckFilm.FACE_HEIGHT_MM, 0.0) to palm(-30.0)
        val high = tip(17.0, -50.0, FingerCursor.MAX_ABOVE_MM + 5) to null
        assertNull(FingerCursor.pressingThumb(listOf(onFace, off), faceToHead))
        assertNull(FingerCursor.pressingThumb(listOf(onFace, high), faceToHead))
    }

    @Test
    fun `a pointing hand's thumb is not a pressing thumb`() {
        val pointing = tip(0.0, 0.0, -8.0) to palm(60.0)
        assertNull(FingerCursor.pressingThumb(listOf(pointing), faceToHead))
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
        assertEquals(false, press.update(2.0))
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
    fun `the face maps onto the screen's pixels by its width`() {
        val (x, y) = FingerCursor.toPx(FingerCursor.OnFace(0.0, 0.0, 0.0), 540, 1220)
        assertEquals(270f, x, 1e-3f)
        assertEquals(610f, y, 1e-3f)
        val (right, _) = FingerCursor.toPx(FingerCursor.OnFace(PuckFilm.FACE_WIDTH_MM / 2, 0.0, 0.0), 540, 1220)
        assertEquals(539f, right, 1e-3f)
    }
}
