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

    /** Rests [tip] still for [ms] from [from] (the puck at [place]), then taps; what the tap did. */
    private fun restAndTap(touch: FingerTouch, from: Long, ms: Long, tip: DoubleArray, place: Rigid = faceToHead): FingerTouch.Step {
        var time = from
        while (time < from + ms) {
            touch.sample(time, place, listOf(tip))
            time += FRAME_MS
        }
        return touch.tap(time)
    }

    @Test
    fun `resting on each target and tapping gives the correction`() {
        val touch = FingerTouch(targets)
        var time = 0L
        for (target in targets.indices) {
            assertEquals(target, touch.next)
            val took = restAndTap(touch, time, 2 * FingerTouch.STILL_MS, fingertip(target)) as FingerTouch.Step.Took
            assertEquals(target, took.target)
            time += 10_000
        }
        assertTrue(touch.sample(time, faceToHead, emptyList()) is FingerTouch.Step.Done)
        assertTrue(touch.tap(time) is FingerTouch.Step.Done)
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
                assertTrue(restAndTap(touch, time, 2 * FingerTouch.STILL_MS, tip, places[place]) is FingerTouch.Step.Took)
                time += 10_000
            }
        }
        assertTrue(touch.isDone)
        assertSame(error, touch.fit()!!.rigid, 2e-4)
    }

    @Test
    fun `without a tap, a finger resting on a target is not taken`() {
        val touch = FingerTouch(targets, nearM = FingerTouch.NEAR_GENERIC_M)
        repeat(500) { i -> assertTrue(touch.sample(i * FRAME_MS, faceToHead, listOf(fingertip(0))) is FingerTouch.Step.Waiting) }
        assertEquals(0, touch.taken)
    }

    @Test
    fun `a tap with the finger far from the target, or moving, takes nothing`() {
        val touch = FingerTouch(targets)
        // The second target while the first is wanted
        val far = restAndTap(touch, 0, 2 * FingerTouch.STILL_MS, fingertip(1)) as FingerTouch.Step.Missed
        assertEquals(FingerTouch.Miss.NOT_NEAR, far.why)
        // Near the first target but sliding back and forth by 1.5 cm
        val near = fingertip(0)
        var time = 10_000L
        repeat(60) { i ->
            val wobble = if (i % 2 == 0) 0.01 else -0.005
            touch.sample(time, faceToHead, listOf(doubleArrayOf(near[0] + wobble, near[1], near[2])))
            time += FRAME_MS
        }
        assertEquals(FingerTouch.Miss.MOVING, (touch.tap(time) as FingerTouch.Step.Missed).why)
        // A rest long before the tap is not the tap's
        time += 20_000
        restAndTap(touch, time, 2 * FingerTouch.STILL_MS, near)
        assertEquals(1, touch.taken)
        val late = touch.tap(time + 2 * FingerTouch.STILL_MS + FingerTouch.KEEP_MS + 100)
        assertTrue(late is FingerTouch.Step.Missed)
        assertNull(touch.fit())
    }

    @Test
    fun `a second tap with the finger still on the target taken does not take the next`() {
        val wide = FingerTouch(targets, nearM = FingerTouch.NEAR_GENERIC_M)
        assertTrue(restAndTap(wide, 0, 2 * FingerTouch.STILL_MS, fingertip(0)) is FingerTouch.Step.Took)
        // Still on the first target, 35 mm from the second (within 50 mm): another press a while later
        assertTrue(restAndTap(wide, 1_000, 3 * FingerTouch.STILL_MS, fingertip(0)) is FingerTouch.Step.Missed)
        assertEquals(1, wide.next)
        // Moved onto the second: taken
        assertTrue(restAndTap(wide, 5_000, 2 * FingerTouch.STILL_MS, fingertip(1)) is FingerTouch.Step.Took)
    }

    @Test
    fun `a tap after the frames stopped, or after the finger left, takes nothing`() {
        val touch = FingerTouch(targets)
        var time = 0L
        while (time < 2 * FingerTouch.STILL_MS) {
            touch.sample(time, faceToHead, listOf(fingertip(0)))
            time += FRAME_MS
        }
        // No frames since (the puck not seen): a tap a second later is past the rest
        assertTrue(touch.tap(time + 1_000) is FingerTouch.Step.Missed)
        // The finger moved off for most of a second, then a tap
        repeat(40) {
            touch.sample(time, faceToHead, listOf(fingertip(1)))
            time += FRAME_MS
        }
        assertTrue(touch.tap(time) is FingerTouch.Step.Missed)
        assertEquals(0, touch.taken)
    }

    @Test
    fun `only the rest while the finger touched the film counts`() {
        val touch = FingerTouch(targets)
        var time = 0L
        // Resting near the target, but above the film (not yet touching), then laid on it while still moving
        while (time < 2 * FingerTouch.STILL_MS) {
            touch.sample(time, faceToHead, listOf(fingertip(0)))
            time += FRAME_MS
        }
        val touchedAt = time
        repeat(10) { i ->
            val tip = fingertip(0)
            touch.sample(time, faceToHead, listOf(doubleArrayOf(tip[0] + (if (i % 2 == 0) 0.006 else -0.006), tip[1], tip[2])))
            time += FRAME_MS
        }
        assertTrue(touch.tap(time, sinceMs = touchedAt) is FingerTouch.Step.Missed)
    }

    @Test
    fun `the finger's lift for the tap is left out`() {
        val touch = FingerTouch(targets)
        val tip = fingertip(0)
        var time = 0L
        while (time < 2 * FingerTouch.STILL_MS) {
            touch.sample(time, faceToHead, listOf(tip))
            time += FRAME_MS
        }
        // Lifting 8 mm off the film and coming back down, as a tap does
        listOf(0.003, 0.006, 0.008, 0.006, 0.003).forEach { up ->
            touch.sample(time, faceToHead, listOf(doubleArrayOf(tip[0], tip[1], tip[2] + up)))
            time += FRAME_MS
        }
        val took = touch.tap(time) as FingerTouch.Step.Took
        val restOffset = DoubleArray(3) { tip[it] - faceToHead.apply(targets[0])[it] }
        // The finger's radius moves the point into the face (z here); the lift adds nothing
        assertEquals(restOffset[0], took.offsetM[0], 1e-9)
        assertEquals(restOffset[1], took.offsetM[1], 1e-9)
    }

    @Test
    fun `from a generic camera position, a finger a few cm off as tracked is still taken`() {
        val off = fingertip(0).let { doubleArrayOf(it[0] + 0.03, it[1], it[2]) } // 30 mm: the camera off by about that
        assertTrue(restAndTap(FingerTouch(targets), 0, 2 * FingerTouch.STILL_MS, off) is FingerTouch.Step.Missed)
        val wide = FingerTouch(targets, nearM = FingerTouch.NEAR_GENERIC_M)
        assertTrue(restAndTap(wide, 0, 2 * FingerTouch.STILL_MS, off) is FingerTouch.Step.Took)
        // The next target, the puck having moved meanwhile: taken as well
        val moved = turn(5.0, 0.0, 1.0, 0.0, doubleArrayOf(0.02, 0.0, 0.0)) * faceToHead
        val next = moved.apply(targets[1]).let { doubleArrayOf(it[0] + 0.03, it[1], it[2]) }
        assertTrue(restAndTap(wide, 10_000, 2 * FingerTouch.STILL_MS, next, moved) is FingerTouch.Step.Took)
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
