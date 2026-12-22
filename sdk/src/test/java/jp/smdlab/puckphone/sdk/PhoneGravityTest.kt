package jp.smdlab.puckphone.sdk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneGravityTest {

    @Test
    fun `a phone lying flat feels gravity into the screen`() {
        assertArrayEquals(floatArrayOf(0f, 0f, -9.81f), PhoneGravity.toScreenFrame(floatArrayOf(0f, 0f, 9.81f)), 0f)
    }

    @Test
    fun `a phone held upright feels gravity down the screen`() {
        assertEquals(9.81f, PhoneGravity.toScreenFrame(floatArrayOf(0f, 9.81f, 0f))[1], 0f)
    }

    @Test
    fun `a phone tipped to the right feels gravity to the right`() {
        // Right edge down: the sensor reads the holding push toward the upper left, -x
        assertEquals(9.81f, PhoneGravity.toScreenFrame(floatArrayOf(-9.81f, 0f, 0f))[0], 0f)
    }
}
