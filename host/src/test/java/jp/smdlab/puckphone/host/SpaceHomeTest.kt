package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpaceHomeTest {

    @Test
    fun `looking ahead (-z), the screen stands ahead, a little low, facing back (+z)`() {
        val p = checkNotNull(SpaceHome.inFrontOf(0f, 1.6f, 0f, 0f, 0f, -2f))
        assertEquals(0f, p.x, 1e-5f)
        assertEquals(1.6f - SpaceHome.BELOW_GAZE_M, p.y, 1e-5f)
        assertEquals(-SpaceHome.DISTANCE_M, p.z, 1e-5f)
        assertEquals(0f, p.turnDeg, 1e-3f)
    }

    @Test
    fun `looking right (+x), the screen stands to the right, turned to face the head`() {
        val p = checkNotNull(SpaceHome.inFrontOf(1f, 0f, 2f, 1f, 0f, 0f))
        assertEquals(1f + SpaceHome.DISTANCE_M, p.x, 1e-5f)
        assertEquals(2f, p.z, 1e-5f)
        // Turned -90 about y, the panel's +z points to -x: back at the head
        assertEquals(-90f, p.turnDeg, 1e-3f)
    }

    @Test
    fun `looking back (+z) or aslant, the screen still turns to face the head`() {
        assertEquals(180f, kotlin.math.abs(checkNotNull(SpaceHome.inFrontOf(0f, 0f, 0f, 0f, 0f, 1f)).turnDeg), 1e-3f)
        // Looking to -x and -z: the panel's +z must point to +x and +z, 45 degrees
        assertEquals(45f, checkNotNull(SpaceHome.inFrontOf(0f, 0f, 0f, -1f, 0f, -1f)).turnDeg, 1e-3f)
    }

    @Test
    fun `looking down, it goes down the gaze but stays upright`() {
        val p = checkNotNull(SpaceHome.inFrontOf(0f, 0f, 0f, 0f, -1f, -1f))
        val d = SpaceHome.DISTANCE_M / kotlin.math.sqrt(2f)
        assertEquals(-d - SpaceHome.BELOW_GAZE_M, p.y, 1e-5f)
        assertEquals(-d, p.z, 1e-5f)
        assertEquals(0f, p.turnDeg, 1e-3f)
    }

    @Test
    fun `over the puck, the screen's bottom edge is just above it and it faces the head`() {
        val p = checkNotNull(SpaceHome.abovePuck(0.1f, 1.0f, -0.3f, 0.1f, 0.2f, 0.16f))
        assertEquals(0.1f, p.x, 1e-5f)
        assertEquals(1.0f + SpaceHome.ABOVE_PUCK_M + 0.08f, p.y, 1e-5f)
        assertEquals(-0.3f, p.z, 1e-5f)
        assertEquals(0f, p.turnDeg, 1e-3f) // the head is at +z from the puck
        assertEquals(90f, checkNotNull(SpaceHome.abovePuck(0f, 0f, 0f, 1f, 0f, 0.1f)).turnDeg, 1e-3f)
        assertEquals(180f, kotlin.math.abs(checkNotNull(SpaceHome.abovePuck(0f, 0f, 0f, 0f, -1f, 0.1f)).turnDeg), 1e-3f)
        assertEquals(0f, checkNotNull(SpaceHome.abovePuck(0f, 0f, 0f, 0f, 0f, 0.1f)).turnDeg, 1e-3f) // head right above
    }

    @Test
    fun `a pose gone NaN gives no place over the puck`() {
        assertNull(SpaceHome.abovePuck(Float.NaN, 0f, 0f, 0f, 1f, 0.1f))
        assertNull(SpaceHome.abovePuck(0f, 0f, 0f, Float.NaN, 1f, 0.1f))
        assertNull(SpaceHome.inFrontOf(Float.NaN, 0f, 0f, 0f, 0f, -1f))
    }

    @Test
    fun `no direction gives no place`() {
        assertNull(SpaceHome.inFrontOf(0f, 0f, 0f, 0f, 0f, 0f))
        assertNull(SpaceHome.inFrontOf(0f, 0f, 0f, Float.NaN, 0f, -1f))
    }

    @Test
    fun `over the puck a large model is made small, a small one and one away from it are as asked`() {
        assertEquals(SpaceHome.ON_PUCK_MODEL_M, SpaceHome.modelSizeM(0.5f, isNearHand = true), 0f)
        assertEquals(0.1f, SpaceHome.modelSizeM(0.1f, isNearHand = true), 0f)
        assertEquals(0.5f, SpaceHome.modelSizeM(0.5f, isNearHand = false), 0f)
    }
}
