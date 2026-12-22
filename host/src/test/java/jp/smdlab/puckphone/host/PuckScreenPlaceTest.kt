package jp.smdlab.puckphone.host

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PuckScreenPlaceTest {
    private val place = PuckScreenPlace()
    private val head = Pose(Vector3(0f, 1.5f, 0f))
    private val onPuck = PuckScreenPlace.Shown(Pose(Vector3(0.1f, 1.2f, -0.4f)), 0.058f)

    /** Frames every 10 ms from [fromMs] until [untilMs]; the last one's answer. */
    private fun run(fromMs: Long, untilMs: Long, puck: PuckScreenPlace.Shown?, head: Pose? = this.head): PuckScreenPlace.Shown? =
        (fromMs..untilMs step 10).map { place.next(it, puck, head) }.last()

    private fun lookingRight(deg: Float) = Pose(head.translation, Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), -deg))

    private fun assertNear(expected: Vector3, actual: Vector3, within: Float = 1e-3f) =
        assertTrue("$expected but $actual", (expected - actual).length < within)

    @Test
    fun `a seen puck has the screen on it at once`() = assertEquals(onPuck, place.next(0, onPuck, head))

    @Test
    fun `just lost the screen stays there faint`() {
        run(0, 100, onPuck)
        val shown = checkNotNull(run(110, 100 + PuckScreenPlace.HOLD_MS - 10, null))
        assertNear(onPuck.pose.translation, shown.pose.translation)
        assertEquals(onPuck.widthM, shown.widthM, 1e-4f)
        assertEquals(PuckScreenPlace.FAINT, shown.alpha, 1e-3f)
    }

    @Test
    fun `lost for longer it floats before the eyes a little below the gaze and faces them`() {
        run(0, 100, onPuck)
        val shown = checkNotNull(run(110, 3000, null))
        assertNear(Vector3(0f, 1.5f - PuckScreenPlace.BELOW_GAZE_M, -PuckScreenPlace.DISTANCE_M), shown.pose.translation)
        assertEquals(PuckScreenPlace.FLOATING_WIDTH_M, shown.widthM, 1e-4f)
        assertEquals(1f, shown.alpha, 1e-3f)
        val toHead = (head.translation - shown.pose.translation).toNormalized()
        assertNear(toHead, shown.pose.rotation * Vector3(0f, 0f, 1f))
    }

    @Test
    fun `it never jumps on the way out or back`() {
        var before = checkNotNull(run(0, 100, onPuck))
        for (ms in 110L..4000L step 10) {
            val now = checkNotNull(place.next(ms, if (ms < 3000) null else onPuck, head))
            assertTrue("jump at $ms", (now.pose.translation - before.pose.translation).length < 0.05f)
            before = now
        }
        assertEquals(onPuck, before)
    }

    @Test
    fun `seen again while held it goes on from where it is`() {
        run(0, 100, onPuck)
        val held = checkNotNull(run(110, 600, null))
        val movedPuck = onPuck.copy(pose = Pose(Vector3(0.3f, 1.2f, -0.4f)))
        assertNear(held.pose.translation, checkNotNull(place.next(610, movedPuck, head)).pose.translation, within = 0.01f)
        assertEquals(movedPuck, run(620, 610 + PuckScreenPlace.RETURN_MS, movedPuck))
    }

    @Test
    fun `lost again on the way back it stays where it had got to`() {
        run(0, 100, onPuck)
        run(110, 3000, null)
        val onTheWay = checkNotNull(run(3010, 3120, onPuck))
        val shown = checkNotNull(run(3130, 3130 + PuckScreenPlace.HOLD_MS - 20, null))
        assertNear(onTheWay.pose.translation, shown.pose.translation)
    }

    @Test
    fun `looking away is counted afresh after the head was lost`() {
        run(0, 3500, null)
        run(3510, 3700, null, lookingRight(90f))
        run(3710, 5000, null, head = null)
        val shown = checkNotNull(run(5010, 5300, null, lookingRight(90f)))
        assertNear(Vector3(0f, 1.5f - PuckScreenPlace.BELOW_GAZE_M, -PuckScreenPlace.DISTANCE_M), shown.pose.translation)
    }

    @Test
    fun `after a reset the puck has the screen at once`() {
        run(0, 3500, null)
        place.reset()
        assertEquals(onPuck, place.next(3510, onPuck, head))
    }

    @Test
    fun `a glance aside leaves the floating screen where it is`() {
        run(0, 3500, null)
        val before = checkNotNull(run(3510, 4000, null, lookingRight(60f)))
        assertNear(Vector3(0f, 1.5f - PuckScreenPlace.BELOW_GAZE_M, -PuckScreenPlace.DISTANCE_M), before.pose.translation)
    }

    @Test
    fun `small turns of the head leave it where it is`() {
        run(0, 3500, null)
        val shown = checkNotNull(run(3510, 9000, null, lookingRight(15f)))
        assertNear(Vector3(0f, 1.5f - PuckScreenPlace.BELOW_GAZE_M, -PuckScreenPlace.DISTANCE_M), shown.pose.translation)
    }

    @Test
    fun `turned away for long it comes along`() {
        run(0, 3500, null)
        val shown = checkNotNull(run(3510, 6500, null, lookingRight(90f)))
        assertNear(Vector3(PuckScreenPlace.DISTANCE_M, 1.5f - PuckScreenPlace.BELOW_GAZE_M, 0f), shown.pose.translation)
    }

    @Test
    fun `at the start it is unseen, and the puck found has it at once`() {
        assertEquals(0f, checkNotNull(run(0, PuckScreenPlace.START_MS - 10, null)).alpha, 0f)
        assertEquals(onPuck, place.next(PuckScreenPlace.START_MS, onPuck, head))
    }

    @Test
    fun `never found it floats, once the head is known`() {
        assertNull(run(0, 5000, null, head = null))
        val shown = checkNotNull(place.next(5010, null, head))
        assertNear(Vector3(0f, 1.5f - PuckScreenPlace.BELOW_GAZE_M, -PuckScreenPlace.DISTANCE_M), shown.pose.translation)
        assertEquals(1f, shown.alpha, 1e-3f)
    }

    @Test
    fun `a folio's turn comes in smoothly with the floating`() {
        val turn = Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), 40f)
        fun facing(ms: Long, puck: PuckScreenPlace.Shown?) = checkNotNull(place.next(ms, puck, head, turn)).pose.rotation * Vector3(0f, 0f, 1f)
        var before = facing(0, onPuck)
        for (ms in 10L..5000L step 10) {
            val now = facing(ms, if (ms in 100L..3000L) null else onPuck)
            assertTrue("jump at $ms", (now - before).length < 0.06f)
            before = now
        }
    }

    @Test
    fun `without the head it stays held where it was`() {
        run(0, 100, onPuck)
        val shown = checkNotNull(run(110, 5000, null, head = null))
        assertNear(onPuck.pose.translation, shown.pose.translation)
    }
}
