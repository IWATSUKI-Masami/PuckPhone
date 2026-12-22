package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class PoseLeadTest {
    private val lead = PoseLead()

    private fun pose(x: Double, aboutZDeg: Double = 0.0): Rigid {
        val half = Math.toRadians(aboutZDeg) / 2
        return Rigid.fromQuaternion(0.0, 0.0, sin(half), cos(half), doubleArrayOf(x, 0.1, -0.5))
    }

    /** A pose every 40 ms up to 400 ms. */
    private fun feed(at: (Double) -> Rigid) = (0..10).forEach { lead.add(it * 40L, at(it * 0.04)) }

    private fun assertNear(expected: Rigid, actual: Rigid?, metres: Double = 1e-6, degrees: Double = 1e-3) {
        assertNotNull(actual)
        val (m, d) = expected.differenceTo(actual!!).let { it[0] to it[1] }
        assertEquals(0.0, m, metres)
        assertEquals(0.0, d, degrees)
    }

    @Test
    fun `gives nothing before any pose`() = assertNull(lead.at(0))

    @Test
    fun `a single pose stays where it is`() {
        lead.add(0, pose(0.2, 30.0))
        assertNear(pose(0.2, 30.0), lead.at(80))
    }

    @Test
    fun `a steady move goes on`() {
        feed { pose(0.3 * it) }
        assertNear(pose(0.3 * 0.48), lead.at(480))
    }

    @Test
    fun `a steady turn goes on about the thing's own axis, also past half a turn`() {
        feed { pose(0.0, 170 + 90 * it) }
        assertNear(pose(0.0, 170 + 90 * 0.48), lead.at(480))
    }

    @Test
    fun `at rest the shake is not made larger`() {
        feed { pose(if ((it * 25).toInt() % 2 == 0) 0.0 else 0.0008) }
        assertNear(pose(0.0), lead.at(480), metres = 1e-9)
    }

    @Test
    fun `never further ahead than the limit`() {
        feed { pose(0.3 * it) }
        assertNear(pose(0.3 * (0.4 + PoseLead.MAX_LEAD_MS / 1000.0)), lead.at(5000))
    }

    @Test
    fun `after a gap or a jump the old speed is forgotten`() {
        feed { pose(0.3 * it) }
        lead.add(400 + PoseLead.MAX_GAP_MS + 1, pose(0.2))
        assertNear(pose(0.2), lead.at(700))

        lead.clear()
        feed { pose(0.3 * it) }
        lead.add(440, pose(0.6))
        assertNear(pose(0.6), lead.at(500))
    }

    @Test
    fun `stops soon after the thing does`() {
        feed { pose(0.3 * it) }
        lead.add(440, pose(0.12))
        lead.add(480, pose(0.12))
        lead.add(520, pose(0.12))
        assertNear(pose(0.12), lead.at(580))
    }

    @Test
    fun `an older pose is dropped`() {
        lead.add(100, pose(0.1))
        lead.add(90, pose(0.5))
        assertNear(pose(0.1), lead.at(100))
    }
}
