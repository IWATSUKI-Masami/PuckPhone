package jp.smdlab.puckphone.host

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class FingerAlignTest {

    /** A turn of [deg] about the unit axis (x, y, z), then a shift. */
    private fun turn(deg: Double, x: Double, y: Double, z: Double, shift: DoubleArray = DoubleArray(3)): Rigid {
        val h = Math.toRadians(deg) / 2
        return Rigid.fromQuaternion(x * sin(h), y * sin(h), z * sin(h), cos(h), shift)
    }

    private fun assertSame(expected: Rigid, actual: Rigid, delta: Double) {
        assertArrayEquals(expected.rotation, actual.rotation, delta)
        assertArrayEquals(expected.translation, actual.translation, delta)
    }

    /** The film's touch points, in metres on the face. */
    private val targets = PuckFilm.TOUCH_POINT_IDS.map { id ->
        val (x, y) = PuckFilm.centre(id)!!
        doubleArrayOf(x / 1000, y / 1000, 0.0)
    }

    @Test
    fun `the touch points are the crosses printed on page 3`() {
        val mm = PuckFilm.TOUCH_POINT_IDS.map { PuckFilm.centre(it)!! }
        assertEquals(listOf(-17.5 to -52.5, 17.5 to -52.5, 0.0 to 0.0, -17.5 to 52.5, 17.5 to 52.5), mm)
    }

    @Test
    fun `inverse undoes a transform`() {
        val a = turn(40.0, 0.0, 0.6, 0.8, doubleArrayOf(0.1, -0.2, 0.3))
        assertSame(Rigid.IDENTITY, a.inverse() * a, 1e-12)
        assertSame(Rigid.IDENTITY, a * a.inverse(), 1e-12)
        assertSame(a, Rigid.fromRows(a.rows())!!, 1e-12)
    }

    @Test
    fun `the fit finds the transform between two sets of points`() {
        val truth = turn(3.0, 0.48, 0.6, 0.64, doubleArrayOf(0.004, -0.006, 0.002))
        val from = targets.map { doubleArrayOf(it[0], it[1], 0.4 + it[2]) }
        val fit = PointFit.rigid(from, from.map(truth::apply))!!
        assertSame(truth, fit.rigid, 1e-9)
        assertEquals(0.0, fit.rmsM, 1e-9)
    }

    @Test
    fun `a large turn and a half turn are found too`() {
        listOf(turn(120.0, 0.0, 0.0, 1.0), turn(180.0, 1.0, 0.0, 0.0, doubleArrayOf(0.1, 0.0, 0.0))).forEach { truth ->
            val from = targets + listOf(doubleArrayOf(0.01, 0.02, 0.03))
            assertSame(truth, PointFit.rigid(from, from.map(truth::apply))!!.rigid, 1e-9)
        }
    }

    @Test
    fun `with noise the fit is close and says how far off the points are`() {
        val random = Random(7)
        val truth = turn(1.0, 0.0, 1.0, 0.0, doubleArrayOf(0.005, 0.0, 0.0))
        val from = targets.map { doubleArrayOf(it[0], it[1], 0.4) }
        val to = from.map { p -> truth.apply(p).map { it + (random.nextDouble() - 0.5) * 0.002 }.toDoubleArray() }
        val fit = PointFit.rigid(from, to)!!
        assertTrue(fit.rmsM < 0.001)
        from.forEach { p -> assertTrue(PointFit.squaredDistance(fit.rigid.apply(p), truth.apply(p)) < 0.0015 * 0.0015) }
    }

    @Test
    fun `points on a line or too few fix no turn`() {
        val line = listOf(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(0.01, 0.0, 0.0), doubleArrayOf(0.03, 0.0, 0.0))
        assertNull(PointFit.rigid(line, line))
        assertNull(PointFit.rigid(targets.take(2), targets.take(2)))
    }

    /** The puck 40 cm ahead, face toward the eyes; its targets as the tracking sees them and as they really are. */
    private val faceToHead = turn(180.0, 1.0, 0.0, 0.0, doubleArrayOf(0.0, -0.1, -0.4))
    private val error = turn(0.8, 0.0, 1.0, 0.0, doubleArrayOf(0.003, 0.002, 0.0))

    /** Where the fingertip joint is when the finger rests on [target]: above the real film by the finger's radius. */
    private fun fingertip(target: Int): DoubleArray {
        val real = error * faceToHead
        val onFilm = real.apply(targets[target])
        val outOfFace = DoubleArray(3) { -real.rotation[it * 3 + 2] }
        return DoubleArray(3) { onFilm[it] + outOfFace[it] * FingerTouch.FINGER_RADIUS_M }
    }

    @Test
    fun `resting on each target in turn gives the correction`() {
        val touch = FingerTouch(targets)
        var time = 0L
        for (target in targets.indices) {
            assertEquals(target, touch.next)
            var took: FingerTouch.Step.Took? = null
            while (took == null) {
                val step = touch.sample(time, faceToHead, listOf(fingertip(target)))
                took = step as? FingerTouch.Step.Took
                time += FRAME_MS
                assertTrue("took too long", time < (target + 1) * 2 * FingerTouch.HOLD_MS)
            }
            assertEquals(target, took.target)
        }
        assertTrue(touch.sample(time, faceToHead, emptyList()) is FingerTouch.Step.Done)
        val fit = touch.fit()
        assertNotNull(fit)
        // Not exact: the finger's radius is taken along the face as tracked, 0.8° off the real one
        assertSame(error, fit!!.rigid, 2e-4)
        assertTrue(fit.rmsM < 1e-4)
    }

    @Test
    fun `rounds at several places are fitted together`() {
        val places = listOf(faceToHead, turn(20.0, 0.0, 1.0, 0.0, doubleArrayOf(-0.05, -0.05, -0.3)) * turn(180.0, 1.0, 0.0, 0.0))
        val touch = FingerTouch(targets, rounds = places.size)
        var time = 0L
        for (place in places.indices) {
            for (target in targets.indices) {
                assertEquals(place, touch.round)
                assertEquals(target, touch.next)
                val real = error * places[place]
                val onFilm = real.apply(targets[target])
                val tip = DoubleArray(3) { onFilm[it] - real.rotation[it * 3 + 2] * FingerTouch.FINGER_RADIUS_M }
                while (touch.sample(time, places[place], listOf(tip)) !is FingerTouch.Step.Took) {
                    time += FRAME_MS
                }
                time += FRAME_MS
            }
        }
        assertTrue(touch.isDone)
        assertSame(error, touch.fit()!!.rigid, 2e-4)
    }

    @Test
    fun `a finger far from the target, or moving, is not taken`() {
        val touch = FingerTouch(targets)
        val elsewhere = fingertip(1) // the second target while the first is wanted
        repeat(100) { i -> assertTrue(touch.sample(i * FRAME_MS, faceToHead, listOf(elsewhere)) is FingerTouch.Step.Waiting) }
        // Near the first target but sliding back and forth by 2 cm
        val near = fingertip(0)
        repeat(100) { i ->
            val wobble = if (i % 2 == 0) 0.01 else -0.005
            val tip = doubleArrayOf(near[0] + wobble, near[1], near[2])
            assertTrue(touch.sample(i * FRAME_MS, faceToHead, listOf(tip)) is FingerTouch.Step.Waiting)
        }
        assertEquals(0, touch.next)
        assertNull(touch.fit())
    }

    /** Where the finger rests on [target], with the tracking off by [offM] along x (a generic camera position). */
    private fun offBy(target: Int, offM: Double) = fingertip(target).let { doubleArrayOf(it[0] + offM, it[1], it[2]) }

    /** Samples [tip] still for [ms]; how many targets were taken meanwhile. */
    private fun rest(touch: FingerTouch, from: Long, ms: Long, tip: DoubleArray): Int {
        var taken = 0
        var time = from
        while (time < from + ms) {
            if (touch.sample(time, faceToHead, listOf(tip)) is FingerTouch.Step.Took) taken++
            time += FRAME_MS
        }
        return taken
    }

    @Test
    fun `from a generic camera position, a finger a few cm off as tracked is still taken`() {
        val off = offBy(0, 0.03) // 30 mm: the camera off by about that
        assertEquals(0, rest(FingerTouch(targets), 0, 2 * FingerTouch.HOLD_MS, off))
        assertEquals(1, rest(FingerTouch(targets, firstNearM = FingerTouch.NEAR_GENERIC_M), 0, 2 * FingerTouch.HOLD_MS, off))
    }

    @Test
    fun `a finger left on a target taken is not taken again for its neighbour`() {
        val touch = FingerTouch(targets, firstNearM = FingerTouch.NEAR_GENERIC_M)
        assertEquals(1, rest(touch, 0, 2 * FingerTouch.HOLD_MS, offBy(0, 0.03)))
        // Still on the first target, long after: the second (35 mm away) is looked for 30 mm off, as the first was
        assertEquals(0, rest(touch, 10_000, 5 * FingerTouch.HOLD_MS, offBy(0, 0.03)))
        assertEquals(1, touch.next)
        // On the second target, off as the first: taken
        assertEquals(1, rest(touch, 20_000, 2 * FingerTouch.HOLD_MS, offBy(1, 0.03)))
    }

    @Test
    fun `the hold builds up while the finger rests`() {
        val touch = FingerTouch(targets)
        val first = touch.sample(0, faceToHead, listOf(fingertip(0))) as FingerTouch.Step.Waiting
        val later = touch.sample(FingerTouch.HOLD_MS / 2, faceToHead, listOf(fingertip(0))) as FingerTouch.Step.Waiting
        assertEquals(0f, first.held, 1e-6f)
        assertEquals(0.5f, later.held, 0.01f)
        val none = touch.sample(FingerTouch.HOLD_MS, faceToHead, emptyList()) as FingerTouch.Step.Waiting
        assertNull(none.distanceM)
        assertEquals(0f, none.held, 1e-6f)
    }

    @Test
    fun `a place's frame stands ahead, a little below the eyes, turned as told`() {
        val straight = PuckPlace("", across = 0f, distanceM = 0.4f, yawDeg = 0f, pitchDeg = 0f).panelToHead()
        assertArrayEquals(Rigid.IDENTITY.rotation, straight.rotation, 1e-9)
        assertEquals(0.0, straight.translation[0], 1e-9)
        assertTrue(straight.translation[1] < 0)
        assertEquals(-0.4, straight.translation[2], 1e-6)

        // Right edge away: the frame's x axis points away from the eyes (-z in the head)
        val turned = PuckPlace("", across = -0.6f, distanceM = 0.3f, yawDeg = 25f, pitchDeg = 0f).panelToHead()
        val right = turned.apply(doubleArrayOf(0.03, 0.0, 0.0))
        assertTrue(right[2] < turned.translation[2])
        assertTrue(turned.translation[0] < 0)
        // TOP away: the frame's y axis points away too
        val tipped = PuckPlace("", across = 0.6f, distanceM = 0.5f, yawDeg = 0f, pitchDeg = 25f).panelToHead()
        val top = tipped.apply(doubleArrayOf(0.0, 0.06, 0.0))
        assertTrue(top[2] < tipped.translation[2])
        assertEquals(25.0, Rigid.IDENTITY.differenceTo(tipped)[1], 1e-6)
    }

    @Test
    fun `the difference between two poses is their distance and angle`() {
        val a = turn(10.0, 0.0, 0.0, 1.0, doubleArrayOf(0.0, 0.0, -0.4))
        val b = turn(-5.0, 0.0, 0.0, 1.0, doubleArrayOf(0.03, 0.04, -0.4))
        val d = a.differenceTo(b)
        assertEquals(0.05, d[0], 1e-9)
        assertEquals(15.0, d[1], 1e-6)
    }

    private companion object {
        const val FRAME_MS = 16L
    }
}
