package jp.smdlab.puckphone.host

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class CameraFitTest {

    private fun turn(deg: Double, x: Double, y: Double, z: Double, shift: DoubleArray = DoubleArray(3)): Rigid {
        val h = Math.toRadians(deg) / 2
        return Rigid.fromQuaternion(x * sin(h), y * sin(h), z * sin(h), cos(h), shift)
    }

    /** The camera as AuraCalib measured it: flipped to the head's axes, 2 cm up and 2 cm ahead. */
    private val measured = Rigid(doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0), doubleArrayOf(-0.007, 0.022, -0.023))

    /** Five targets on a puck held at three places (25, 40 and 55 cm, turned, as FingerAlign asks), in the camera's axes. */
    private val seen: List<DoubleArray> = run {
        val targets = listOf(-0.0175 to -0.0525, 0.0175 to -0.0525, 0.0 to 0.0, -0.0175 to 0.0525, 0.0175 to 0.0525)
        val places = listOf(
            turn(0.0, 0.0, 1.0, 0.0, doubleArrayOf(0.0, 0.05, 0.40)),
            turn(25.0, 0.0, 1.0, 0.0, doubleArrayOf(-0.10, 0.04, 0.25)),
            turn(25.0, 1.0, 0.0, 0.0, doubleArrayOf(0.15, 0.06, 0.55)),
        )
        places.flatMap { p -> targets.map { (x, y) -> p.apply(doubleArrayOf(x, y, 0.0)) } }
    }

    private fun distance(a: Rigid, b: Rigid) = sqrt((0 until 3).sumOf { (a.translation[it] - b.translation[it]).let { d -> d * d } })

    @Test
    fun `with the true lens, the camera's place is found and the scale stays one`() {
        val truth = turn(3.0, 0.3, 1.0, 0.2) * measured
        val touched = seen.map(truth::apply)
        val tracked = seen.map(measured::apply)
        val fit = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = true))
        assertEquals(1.0, fit.depthScale, 1e-3)
        assertArrayEquals(truth.rotation, fit.cameraToHead.rotation, 1e-4)
        assertTrue(distance(truth, fit.cameraToHead) < 1e-4)
    }

    @Test
    fun `a focal length 6 percent long is found from targets at several distances`() {
        val truth = turn(2.0, 1.0, 0.0, 0.0, doubleArrayOf(0.004, -0.003, 0.002)) * measured
        val touched = seen.map(truth::apply)
        // The camera with too long a focal length puts every target 6 % farther along its axis
        val tracked = seen.map { p -> measured.apply(doubleArrayOf(p[0], p[1], p[2] * 1.06)) }
        val fit = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = true))
        assertEquals(1 / 1.06, fit.depthScale, 2e-3)
        assertTrue(fit.rmsM < 5e-4)
        assertTrue(distance(truth, fit.cameraToHead) < 1e-3)
        assertFalse(CameraFit.isAtEdge(fit.depthScale))
    }

    @Test
    fun `without fitting the scale, a long focal length is left over as distance`() {
        val touched = seen.map(measured::apply)
        val tracked = seen.map { p -> measured.apply(doubleArrayOf(p[0], p[1], p[2] * 1.06)) }
        val rigid = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = false))
        val scaled = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = true))
        assertEquals(1.0, rigid.depthScale, 0.0)
        assertTrue(rigid.rmsM > 3 * scaled.rmsM)
    }

    @Test
    fun `with the finger's noise the scale is within two percent`() {
        val random = Random(7)
        val touched = seen.map { p ->
            measured.apply(p).let { q -> DoubleArray(3) { q[it] + random.nextDouble(-0.004, 0.004) } }
        }
        val tracked = seen.map { p -> measured.apply(doubleArrayOf(p[0], p[1], p[2] * 1.04)) }
        val fit = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = true))
        assertEquals(1 / 1.04, fit.depthScale, 0.02)
    }

    @Test
    fun `a focal length far off is not believed`() {
        val touched = seen.map(measured::apply)
        val tracked = seen.map { p -> measured.apply(doubleArrayOf(p[0], p[1], p[2] * 1.4)) }
        val fit = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = true))
        assertTrue(CameraFit.isAtEdge(fit.depthScale))
    }

    @Test
    fun `targets on a line do not fix the camera`() {
        val line = (0 until 5).map { doubleArrayOf(0.0, 0.01 * it, 0.4) }
        assertEquals(null, CameraFit.fit(measured, line, line, fitDepthScale = true))
    }

    @Test
    fun `a second fit's factor is on top of the first, from the lens's base`() {
        val lens = CameraCalibration(1280, 720, 870.0, 872.0, 632.0, 364.0, DoubleArray(5), measured,
            isModelLens = true, headSource = "model")
        val once = lens.withFit(measured, 0.96, "finger")
        assertEquals(870.0 * 0.96, once.fx, 1e-9)
        assertEquals(872.0 * 0.96, once.fy, 1e-9)
        assertEquals(870.0, once.baseFx, 1e-9)
        val twice = once.withFit(measured, once.focalScale * 1.01, "finger")
        assertEquals(870.0 * 0.96 * 1.01, twice.fx, 1e-9)
        assertEquals(870.0, twice.baseFx, 1e-9)
        assertEquals(632.0, twice.cx, 0.0)
    }
}
