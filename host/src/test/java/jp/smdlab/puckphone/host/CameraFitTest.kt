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

    /** Five targets on a puck held at three places (30, 25 and 40 cm, turned, as FingerAlign asks), in the camera's axes. */
    private val seen: List<DoubleArray> = run {
        val targets = listOf(-0.0175 to -0.0525, 0.0175 to -0.0525, 0.0 to 0.0, -0.0175 to 0.0525, 0.0175 to 0.0525)
        val places = listOf(
            turn(0.0, 0.0, 1.0, 0.0, doubleArrayOf(0.0, 0.05, 0.30)),
            turn(25.0, 0.0, 1.0, 0.0, doubleArrayOf(-0.10, 0.04, 0.25)),
            turn(25.0, 1.0, 0.0, 0.0, doubleArrayOf(0.15, 0.06, 0.40)),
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

    /**
     * Within reach (25 to 40 cm) the factor is told to about 4 % with the finger off by up to 4 mm; 25 to 55 cm told it
     * to 2 %, but the far place was too far to touch. Only the model's lens is corrected by it.
     */
    @Test
    fun `with the finger's noise the scale is within four percent`() {
        val random = Random(7)
        val touched = seen.map { p ->
            measured.apply(p).let { q -> DoubleArray(3) { q[it] + random.nextDouble(-0.004, 0.004) } }
        }
        val tracked = seen.map { p -> measured.apply(doubleArrayOf(p[0], p[1], p[2] * 1.04)) }
        val fit = requireNotNull(CameraFit.fit(measured, tracked, touched, fitDepthScale = true))
        assertEquals(1 / 1.04, fit.depthScale, 0.04)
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

    @Test
    fun `the generic start knows only the field of view and the camera's axes`() {
        val generic = CameraCalibration.generic()
        assertEquals(640 / kotlin.math.tan(Math.toRadians(38.0)), generic.fx, 1e-9)
        assertEquals(generic.fx, generic.fy, 0.0)
        assertEquals(640.0, generic.cx, 0.0)
        assertEquals(360.0, generic.cy, 0.0)
        assertTrue(generic.distortion.all { it == 0.0 })
        assertArrayEquals(measured.rotation, generic.cameraToHead.rotation, 0.0)
        assertArrayEquals(DoubleArray(3), generic.cameraToHead.translation, 0.0)
        assertTrue(generic.isModelLens)
        assertTrue(generic.withFit(measured, 1.05, "finger").isGenericStart)
    }

    @Test
    fun `from the generic start, the finger finds the camera and the focal length`() {
        val generic = CameraCalibration.generic()
        val trueFx = 870.21
        // The true camera, a little turned; the generic lens's shorter focal length puts each target nearer
        val truth = turn(2.0, 0.2, 1.0, 0.0) * measured
        val touched = seen.map(truth::apply)
        val tracked = seen.map { p -> generic.cameraToHead.apply(doubleArrayOf(p[0], p[1], p[2] * generic.fx / trueFx)) }
        val fit = requireNotNull(CameraFit.fit(generic.cameraToHead, tracked, touched, fitDepthScale = true))
        assertEquals(trueFx / generic.fx, fit.depthScale, 2e-3)
        assertFalse(CameraFit.isAtEdge(fit.depthScale))
        assertTrue(distance(truth, fit.cameraToHead) < 1e-3)
        assertTrue(FingerAlign.isBelievable(fit.cameraToHead))
    }

    @Test
    fun `a fit saved from the generic start is not put on the measured lens, nor the other way`() {
        val generic = CameraCalibration.generic()
        val measuredLens = CameraCalibration(1280, 720, 870.21, 872.92, 632.72, 364.64, DoubleArray(5), measured,
            isModelLens = false, headSource = "AuraCalib")
        val fromGeneric = FingerAlign.Companion.SavedFit(measured, 1.06, generic.baseFx)
        val fromMeasured = FingerAlign.Companion.SavedFit(measured, 1.0, measuredLens.baseFx)
        assertTrue(FingerAlign.isForLens(fromGeneric, generic))
        assertFalse(FingerAlign.isForLens(fromGeneric, measuredLens))
        assertFalse(FingerAlign.isForLens(fromMeasured, generic))
        assertTrue(FingerAlign.isForLens(fromGeneric, generic.withFit(measured, 1.06, "finger")))
        assertEquals("汎用の推定値、焦点距離 ×1.060", generic.withFit(measured, 1.06, "finger").lensSource)
    }

    @Test
    fun `a generic start keeps a lens AuraCalib measured, and only moves the camera to the head's centre`() {
        val measuredLens = CameraCalibration(1280, 720, 870.21, 872.92, 632.72, 364.64, doubleArrayOf(-0.03, -0.05, 0.0, 0.0, 0.15),
            measured, isModelLens = false, headSource = "AuraCalib")
        val started = measuredLens.startedGeneric()
        assertEquals(870.21, started.fx, 0.0)
        assertEquals(632.72, started.cx, 0.0)
        assertEquals(0.15, started.distortion[4], 0.0)
        assertFalse(started.isModelLens)
        assertTrue(started.isGenericStart)
        assertArrayEquals(DoubleArray(3), started.cameraToHead.translation, 0.0)
        assertEquals("AuraCalib", started.lensSource)
        assertTrue(started.isCameraGeneric)
        assertFalse(started.withFit(measured, 1.0, "指で合わせた結果").isCameraGeneric)
        assertTrue(CameraCalibration.generic().isCameraGeneric)
        // Without a measured lens, the lens is the generic one too (the model's is this very device's)
        val model = CameraCalibration(1280, 720, 870.21, 872.92, 632.72, 364.64, DoubleArray(5), measured,
            isModelLens = true, headSource = "model")
        assertEquals(CameraCalibration.generic().fx, model.startedGeneric().fx, 0.0)
    }
}
