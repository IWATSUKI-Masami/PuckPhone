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

    /** A film turned [deg] about the y axis (the hinge's direction). */
    private fun turned(deg: Double): Rigid {
        val a = Math.toRadians(deg)
        val c = kotlin.math.cos(a)
        val s = kotlin.math.sin(a)
        return Rigid(doubleArrayOf(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c), doubleArrayOf(0.0, 0.0, 0.3))
    }

    @Test
    fun `the cover's film against the puck's gives the opening angle`() {
        assertEquals(180f, Folio.openingDeg(turned(0.0), turned(0.0)), 1e-3f)
        assertEquals(90f, Folio.openingDeg(turned(0.0), turned(90.0)), 1e-3f)
        assertEquals(120f, Folio.openingDeg(turned(20.0), turned(-40.0)), 1e-3f)
        assertEquals(0f, Folio.openingDeg(turned(0.0), turned(180.0)), 1e-3f)
    }

    @Test
    fun `a cover on the hinge stays along it however far open, and one turned in its plane does not`() {
        for (deg in listOf(0.0, 45.0, 90.0, 180.0)) assertEquals(0f, Folio.offHingeDeg(turned(0.0), turned(deg)), 1e-3f)
        val half = Math.toRadians(20.0)
        val aside = Rigid.fromQuaternion(0.0, 0.0, kotlin.math.sin(half), kotlin.math.cos(half), DoubleArray(3))
        assertEquals(40f, Folio.offHingeDeg(turned(0.0), aside), 1e-3f)
    }

    @Test
    fun `seen, the cover's angle is followed smoothly, and the button's target moves with it`() {
        val dial = Folio.Dial()
        repeat(30) { dial.follow(100f) }
        assertEquals(100f, dial.openingDeg, 0.2f)
        assertEquals(dial.openingDeg, dial.targetDeg, 0f)
        assertFalse(dial.advance(0.1f))
    }

    @Test
    fun `after the cover was seen, the button goes on from the stop nearest it`() {
        val dial = Folio.Dial()
        repeat(30) { dial.follow(95f) }
        assertEquals(30f, dial.next(), 0f) // 90 is nearest, so next is 30
    }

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
