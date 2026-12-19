package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolioTest {

    private val puck = 0.116f
    private val cover = 0.126f
    private val gap = 0.012f
    private val hinge = -puck / 2 - gap

    @Test
    fun `opened flat, the cover lies beside the puck, facing the same way`() {
        val pose = Folio.coverPose(180f, puck, cover, gap)
        assertEquals(hinge - cover / 2, pose.x, 1e-6f)
        assertEquals(0f, pose.z, 1e-6f)
        assertEquals(0f, pose.turnDeg, 1e-6f)
        assertEquals(1f, pose.rotation()[3], 1e-6f)
    }

    @Test
    fun `standing, the cover rises toward the eyes from the hinge`() {
        val pose = Folio.coverPose(90f, puck, cover, gap)
        assertEquals(hinge, pose.x, 1e-6f)
        assertEquals(cover / 2, pose.z, 1e-6f)
        assertEquals(90f, pose.turnDeg, 1e-6f)
        val q = pose.rotation()
        assertEquals(Math.sin(Math.PI / 4).toFloat(), q[1], 1e-6f)
        assertEquals(Math.cos(Math.PI / 4).toFloat(), q[3], 1e-6f)
    }

    @Test
    fun `closed, the cover lies over the puck, and angles past the ends are clamped`() {
        val closed = Folio.coverPose(0f, puck, cover, gap)
        assertEquals(hinge + cover / 2, closed.x, 1e-6f)
        assertEquals(0f, closed.z, 1e-5f)
        assertEquals(closed, Folio.coverPose(-30f, puck, cover, gap))
        assertEquals(Folio.coverPose(180f, puck, cover, gap), Folio.coverPose(200f, puck, cover, gap))
    }

    @Test
    fun `the hand turns the case half the fold, so the eyes look into the book`() {
        assertEquals(0f, Folio.holdTurnDeg(180f), 0f)
        assertEquals(-45f, Folio.holdTurnDeg(90f), 0f)
        // the puck's normal and the cover's are then equally far from the eyes' direction
        val opening = 120f
        val cover = Folio.coverPose(opening, puck, this.cover, gap).turnDeg
        assertEquals(-Folio.holdTurnDeg(opening), cover + Folio.holdTurnDeg(opening), 1e-5f)
    }

    @Test
    fun `the dial moves to each stop at its speed and comes round again`() {
        val dial = Folio.Dial()
        assertFalse(dial.advance(0.1f))
        assertEquals(120f, dial.next(), 0f)
        assertTrue(dial.advance(0.1f))
        assertEquals(180f - Folio.SPEED_DEG_PER_S * 0.1f, dial.openingDeg, 1e-4f)
        // a long pause moves no more than one short step
        dial.advance(5f)
        assertEquals(180f - Folio.SPEED_DEG_PER_S * 0.2f, dial.openingDeg, 1e-3f)
        repeat(20) { dial.advance(0.1f) }
        assertEquals(120f, dial.openingDeg, 0f)
        repeat(Folio.STOPS.size - 1) { dial.next() }
        assertEquals(180f, dial.targetDeg, 0f)
    }
}
