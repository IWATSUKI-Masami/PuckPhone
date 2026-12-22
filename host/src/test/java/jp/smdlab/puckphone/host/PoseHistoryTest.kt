package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class PoseHistoryTest {
    private val ms = 1_000_000L

    private fun yaw(deg: Double, x: Double = 0.0): Rigid {
        val h = Math.toRadians(deg) / 2
        return Rigid.fromQuaternion(0.0, sin(h), 0.0, cos(h), doubleArrayOf(x, 0.0, 0.0))
    }

    @Test
    fun `between two samples the pose is between theirs`() {
        val h = PoseHistory()
        h.add(0, yaw(0.0, 0.0))
        h.add(20 * ms, yaw(10.0, 0.1))
        val d = h.at(5 * ms)!!.differenceTo(yaw(2.5, 0.025))
        assertEquals(0.0, d[0], 1e-9)
        assertEquals(0.0, d[1], 0.01)
    }

    @Test
    fun `the short way round is taken past half a turn`() {
        val mid = PoseHistory.between(yaw(175.0), yaw(185.0), 0.5)
        assertEquals(0.0, mid.differenceTo(yaw(180.0))[1], 0.01)
    }

    @Test
    fun `just outside the samples the nearest is given, further out none`() {
        val h = PoseHistory()
        assertNull(h.at(0))
        val a = yaw(0.0)
        val b = yaw(5.0)
        h.add(1000 * ms, a)
        h.add(1010 * ms, b)
        assertSame(a, h.at(950 * ms))
        assertSame(b, h.at(1100 * ms))
        assertNull(h.at(800 * ms))
        assertNull(h.at(1200 * ms))
    }

    @Test
    fun `across a gap the nearer sample is given, not a mix`() {
        val h = PoseHistory()
        val a = yaw(0.0)
        val b = yaw(90.0)
        h.add(0, a)
        h.add(500 * ms, b)
        assertSame(a, h.at(200 * ms))
        assertSame(b, h.at(300 * ms))
    }

    @Test
    fun `a shorter gap can be asked for`() {
        val h = PoseHistory(maxGapNanos = 30 * ms)
        h.add(0, yaw(0.0))
        assertNotNull(h.at(30 * ms))
        assertNull(h.at(31 * ms))
    }

    @Test
    fun `late samples are dropped, old ones forgotten, and clear empties it`() {
        val h = PoseHistory()
        for (i in 0..200) h.add(i * 10 * ms, yaw(i * 0.1))
        h.add(5 * ms, yaw(90.0))
        assertEquals(0.0, h.at(2000 * ms)!!.differenceTo(yaw(20.0))[1], 0.01)
        assertNotNull(h.at(1000 * ms))
        assertNull(h.at(500 * ms))
        h.clear()
        assertNull(h.at(2000 * ms))
    }

    @Test
    fun `the newest pose is given until it is too old`() {
        val history = PoseHistory(maxGapNanos = 30)
        val pose = Rigid.fromQuaternion(0.0, 0.0, 0.0, 1.0, doubleArrayOf(1.0, 0.0, 0.0))
        assertNull(history.newest(0, maxAgeNanos = 200))
        history.add(1000, pose)
        assertEquals(pose, history.newest(1200, maxAgeNanos = 200))
        assertNull(history.newest(1201, maxAgeNanos = 200))
    }
}
