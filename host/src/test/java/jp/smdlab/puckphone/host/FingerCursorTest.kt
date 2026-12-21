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
    fun `the face maps onto the screen's pixels by its width`() {
        val (x, y) = FingerCursor.toPx(FingerCursor.OnFace(0.0, 0.0, 0.0), 540, 1220)
        assertEquals(270f, x, 1e-3f)
        assertEquals(610f, y, 1e-3f)
        val (right, _) = FingerCursor.toPx(FingerCursor.OnFace(PuckFilm.FACE_WIDTH_MM / 2, 0.0, 0.0), 540, 1220)
        assertEquals(539f, right, 1e-3f)
    }
}
