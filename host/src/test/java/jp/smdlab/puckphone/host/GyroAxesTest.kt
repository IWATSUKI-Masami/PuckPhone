package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class GyroAxesTest {
    private val step = 100_000_000L
    /** As on a phone: x right, y up, z out of the face, on the face's x right, y down, z in. */
    private val asPhone = GyroAxes.AURA_FRONT
    /** The sensor's fixed axes (z up, any heading) in the world's (y up). */
    private val fixedToWorld = turn(40.0, 0.0, 1.0, 0.0) * turn(-90.0, 1.0, 0.0, 0.0)

    private fun turn(deg: Double, x: Double, y: Double, z: Double, at: DoubleArray = DoubleArray(3)): Rigid {
        val h = Math.toRadians(deg) / 2
        return Rigid.fromQuaternion(x * sin(h), y * sin(h), z * sin(h), cos(h), at)
    }

    /** What the sensor reads with the face so: R = W G S⁻¹. */
    private fun sensorOf(face: Rigid, sensorToFace: Rigid) =
        fixedToWorld.inverse() * Rigid(face.rotation, DoubleArray(3)) * sensorToFace

    /** The puck waved about [axes] in turn, as the camera sees it ([noiseDeg]) and as the sensor does. */
    private fun waved(axes: List<Triple<Double, Double, Double>>, sensorToFace: Rigid, noiseDeg: Double = 0.0, still: Boolean = false): GyroAxes {
        val random = Random(1)
        val found = GyroAxes()
        var face = turn(20.0, 1.0, 0.0, 0.0, doubleArrayOf(0.0, 1.2, -0.4))
        for (i in 0 until 40) {
            val (x, y, z) = axes[(i / 3) % axes.size]
            face = face * turn(if (i % 6 < 3) 10.0 else -12.0, x, y, z)
            val seen = face * turn((random.nextDouble() - 0.5) * 2 * noiseDeg, 0.0, 1.0, 0.0)
            found.add(i * step, seen, if (still) Rigid.IDENTITY else sensorOf(face, sensorToFace))
        }
        return found
    }

    private val everyWay = listOf(Triple(1.0, 0.0, 0.0), Triple(0.0, 1.0, 0.0), Triple(0.0, 0.0, 1.0))

    @Test
    fun `there are 24 different ways, all turns`() {
        assertEquals(24, GyroAxes.WAYS.size)
        for (a in GyroAxes.WAYS) {
            assertNotNull(Rigid.fromRows(a.rows()))
            assertEquals(1, GyroAxes.WAYS.count { it.differenceTo(a)[1] < 1.0 })
        }
    }

    @Test
    fun `whichever way the sensor lies, it is found, with the camera's noise too`() {
        for (way in GyroAxes.WAYS) {
            val found = waved(everyWay, way, noiseDeg = 1.5)
            assertEquals(0.0, found.sensorToFace!!.differenceTo(way)[1], 0.01)
            assertTrue(found.unexplained!! < 0.3)
        }
    }

    @Test
    fun `turns about one axis alone do not tell the way`() = assertNull(waved(everyWay.take(1), asPhone).sensorToFace)

    @Test
    fun `a sensor that does not turn with the puck is never used`() = assertNull(waved(everyWay, asPhone, still = true).sensorToFace)

    @Test
    fun `a sensor that stops agreeing is dropped`() {
        val found = waved(everyWay, asPhone)
        assertNotNull(found.sensorToFace)
        for (i in 0 until 40) found.add((40 + i) * step, turn(15.0 * i, 0.0, 1.0, 0.0), Rigid.IDENTITY)
        assertNull(found.sensorToFace)
    }

    @Test
    fun `a known start is used at once, and gives way when another way fits`() {
        val wrong = GyroAxes.WAYS.first { it.differenceTo(asPhone)[1] > 80 }
        val found = GyroAxes(start = wrong)
        assertEquals(0.0, found.sensorToFace!!.differenceTo(wrong)[1], 0.01)
        var face = Rigid.IDENTITY
        for (i in 0 until 30) {
            val (x, y, z) = everyWay[i % 3]
            face = face * turn(15.0, x, y, z)
            found.add(i * step, face, sensorOf(face, asPhone))
        }
        assertEquals(0.0, found.sensorToFace!!.differenceTo(asPhone)[1], 0.01)
    }

    @Test
    fun `a few bad sightings do not undo what was found`() {
        val found = waved(everyWay, asPhone)
        assertNotNull(found.sensorToFace)
        var face = turn(20.0, 1.0, 0.0, 0.0)
        var i = 40
        // Bad ones until the turns no longer fit well enough to be found by, but not as badly as to be lost
        while (found.unexplained!! <= GyroAxes.MAX_UNEXPLAINED) {
            face = face * turn(15.0, 0.0, 1.0, 0.0)
            found.add(i++ * step, face * turn(if (i % 2 == 0) 14.0 else -14.0, 1.0, 0.0, 0.0), sensorOf(face, asPhone))
        }
        assertTrue(found.unexplained!! < GyroAxes.LOST_UNEXPLAINED)
        assertEquals(0.0, found.sensorToFace!!.differenceTo(asPhone)[1], 0.01)
    }

    @Test
    fun `a known start is dropped when the sensor never turns`() {
        val found = GyroAxes(start = asPhone)
        for (i in 0 until 10) found.add(i * step, turn(15.0 * i, 0.0, 1.0, 0.0), Rigid.IDENTITY)
        assertNull(found.sensorToFace)
    }

    @Test
    fun `a wrong start is dropped by turns about one axis, though they do not tell the right way`() {
        val found = GyroAxes(start = GyroAxes.WAYS.first { it.apply(doubleArrayOf(1.0, 0.0, 0.0))[1] > 0.9 })
        for (i in 0 until 10) turn(15.0 * i, 1.0, 0.0, 0.0).let { found.add(i * step, it, sensorOf(it, asPhone)) }
        assertNull(found.sensorToFace)
    }

    @Test
    fun `the face turned by the sensor is where it went, its centre kept`() {
        val before = turn(30.0, 1.0, 0.0, 0.0, doubleArrayOf(0.1, 1.2, -0.4))
        val after = before * turn(25.0, 0.6, 0.8, 0.0)
        val d = GyroAxes.turned(before, asPhone, sensorOf(before, asPhone), sensorOf(after, asPhone)).differenceTo(after)
        assertEquals(0.0, d[0], 1e-9)
        assertEquals(0.0, d[1], 1e-4)
    }

    @Test
    fun `up tells the true pose from one tipped the other way`() {
        val truth = turn(25.0, 1.0, 0.0, 0.0)
        val sensor = sensorOf(truth, asPhone)
        assertEquals(0.0, GyroAxes.upErrorDeg(truth, asPhone, sensor), 1e-4)
        assertEquals(50.0, GyroAxes.upErrorDeg(turn(-25.0, 1.0, 0.0, 0.0), asPhone, sensor), 1e-4)
    }
}
