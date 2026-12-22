package jp.smdlab.puckphone.sample

import org.junit.Assert.assertEquals
import org.junit.Test

class TiltTest {
    @Test
    fun `lying flat is no tilt`() {
        val tilt = Tilt.of(0f, 0f, -9.81f)
        assertEquals(0f, tilt.right, 1e-4f)
        assertEquals(0f, tilt.near, 1e-4f)
        assertEquals("0°", tilt.label)
    }

    @Test
    fun `the right edge down is a tilt to the right`() {
        assertEquals(45f, Tilt.of(5f, 0f, -5f).right, 1e-3f)
    }

    @Test
    fun `held upright is a right angle toward the lower edge`() {
        assertEquals(90f, Tilt.of(0f, 9.81f, 0f).near, 1e-3f)
    }

    @Test
    fun `upright, a slight lean aside stays slight`() {
        assertEquals(1.8f, Tilt.of(0.2f, 9.8f, 0f).right, 0.1f)
    }

    @Test
    fun `a set zero is taken off`() {
        assertEquals(Tilt(5f, -10f), Tilt(15f, 20f) - Tilt(10f, 30f))
    }
}
