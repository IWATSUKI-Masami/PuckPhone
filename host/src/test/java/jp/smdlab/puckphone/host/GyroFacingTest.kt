package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class GyroFacingTest {
    private val facing = GyroFacing()
    private var timeMs = 0L

    private fun turn(x: Double, y: Double, z: Double, deg: Double, at: DoubleArray = DoubleArray(3)): Rigid {
        val half = Math.toRadians(deg) / 2
        return Rigid.fromQuaternion(x * sin(half), y * sin(half), z * sin(half), cos(half), at)
    }

    /** The sensor's fixed axes (z up) in the world (y up), at some heading. */
    private val fixedToWorld = turn(0.0, 1.0, 0.0, 35.0) * turn(1.0, 0.0, 0.0, -90.0)
    private val place = doubleArrayOf(0.1, -0.2, -0.4)

    /** The puck tilted toward the viewer by [tiltDeg], turned by [aboutDeg]. */
    private fun sensor(tiltDeg: Double, aboutDeg: Double = 0.0) = turn(0.0, 0.0, 1.0, aboutDeg) * turn(1.0, 0.0, 0.0, tiltDeg)

    private fun face(sensor: Rigid, fixed: Rigid = fixedToWorld) =
        Rigid((fixed * sensor * GyroAxes.AURA_FRONT.inverse()).rotation, place)

    private fun see(count: Int, sensor: Rigid, face: Rigid = face(sensor)) = repeat(count) {
        timeMs += 35
        facing.add(timeMs, face, sensor)
    }

    private fun assertTurned(expected: Rigid, sensorNow: Rigid, degrees: Double = 0.01) {
        val turned = facing.turned(expected, sensorNow)
        assertNotNull(turned)
        assertEquals(0.0, expected.differenceTo(turned!!)[1], degrees)
        assertTrue(expected.translation.contentEquals(turned.translation))
    }

    @Test
    fun `no answer until a few poses agree`() {
        see(GyroFacing.FIRST_POSES - 1, sensor(40.0))
        assertNull(facing.turned(face(sensor(40.0)), sensor(40.0)))
        see(1, sensor(40.0))
        assertTurned(face(sensor(40.0)), sensor(40.0))
    }

    @Test
    fun `turns on with the sensor before the film's next pose`() {
        see(20, sensor(40.0))
        assertTurned(face(sensor(65.0, 50.0)), sensor(65.0, 50.0))
    }

    @Test
    fun `a film seen tipped the wrong way for seconds changes nothing`() {
        see(20, sensor(40.0))
        see(110, sensor(40.0), face(sensor(40.0)) * turn(1.0, 0.0, 0.0, 60.0))
        assertTurned(face(sensor(40.0)), sensor(40.0))
    }

    @Test
    fun `a film seen turned about the vertical for seconds changes nothing`() {
        see(20, sensor(40.0))
        see(GyroFacing.OTHER_POSES - 1, sensor(40.0), turn(0.0, 1.0, 0.0, 45.0) * face(sensor(40.0)))
        assertTurned(face(sensor(40.0)), sensor(40.0))
    }

    @Test
    fun `a heading that stays changed is taken over`() {
        see(20, sensor(40.0))
        val moved = turn(0.0, 1.0, 0.0, 45.0) * fixedToWorld
        see(GyroFacing.OTHER_POSES, sensor(40.0), face(sensor(40.0), moved))
        assertTurned(face(sensor(20.0), moved), sensor(20.0))
    }

    @Test
    fun `a film that does not turn with the puck is given up`() {
        see(20, sensor(40.0))
        see((GyroFacing.LOST_MS / 35).toInt() + 2, sensor(0.0), face(sensor(40.0)))
        assertNull(facing.turned(face(sensor(40.0)), sensor(0.0)))
    }

    @Test
    fun `a film out of sight for long keeps the answer, though first seen wrong again`() {
        see(20, sensor(40.0))
        timeMs += 60_000
        see(20, sensor(40.0), face(sensor(40.0)) * turn(1.0, 0.0, 0.0, 60.0))
        assertTurned(face(sensor(40.0)), sensor(40.0))
    }

    @Test
    fun `a film stuck on the other way round gives no answer`() {
        repeat(40) { see(1, sensor(40.0), face(sensor(40.0)) * turn(0.0, 0.0, 1.0, 180.0)) }
        assertNull(facing.turned(face(sensor(40.0)), sensor(40.0)))
    }

    @Test
    fun `the shake of the film's poses is smoothed away`() {
        repeat(100) { see(1, sensor(40.0), face(sensor(40.0)) * turn(1.0, 0.0, 0.0, if (it % 2 == 0) 2.0 else -2.0)) }
        assertTurned(face(sensor(40.0)), sensor(40.0), degrees = 0.2)
    }
}
