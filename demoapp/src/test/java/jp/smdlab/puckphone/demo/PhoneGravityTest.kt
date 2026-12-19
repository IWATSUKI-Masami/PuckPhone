package jp.smdlab.puckphone.demo

import jp.smdlab.puckphone.demo.maze.Vec3
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneGravityTest {

    @Test
    fun `a phone lying flat feels gravity into the screen`() {
        assertEquals(Vec3(-0f, 0f, -9.81f), PhoneGravity.toScreenFrame(floatArrayOf(0f, 0f, 9.81f)))
    }

    @Test
    fun `a phone held upright feels gravity down the screen`() {
        assertEquals(9.81f, PhoneGravity.toScreenFrame(floatArrayOf(0f, 9.81f, 0f)).y, 0f)
    }

    @Test
    fun `a phone tipped to the right feels gravity to the right`() {
        // Right edge down: the sensor reads the holding push toward the upper left, -x
        assertEquals(9.81f, PhoneGravity.toScreenFrame(floatArrayOf(-9.81f, 0f, 0f)).x, 0f)
    }
}
