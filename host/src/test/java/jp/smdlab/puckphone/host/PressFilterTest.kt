package jp.smdlab.puckphone.host

import jp.smdlab.puckphone.host.PressFilter.By
import org.junit.Assert.assertEquals
import org.junit.Test

class PressFilterTest {

    private val filter = PressFilter()

    @Test
    fun `one press seen by the fingertip and then by the pad goes once`() {
        assertEquals(true, filter.accept(By.FINGERTIP, 1000, 500f, 1040f))
        assertEquals(false, filter.accept(By.PAD, 1300, 510f, 1045f))
        assertEquals(false, filter.accept(By.HAND, 1350, 505f, 1040f))
    }

    @Test
    fun `quick clicks of the pad on one key all count`() {
        listOf(1000L, 1200L, 1400L).forEach { assertEquals(true, filter.accept(By.PAD, it, 500f, 1040f)) }
    }

    @Test
    fun `two keys typed quickly both count`() {
        assertEquals(true, filter.accept(By.FINGERTIP, 1000, 100f, 800f))
        assertEquals(true, filter.accept(By.FINGERTIP, 1300, 300f, 800f))
    }

    @Test
    fun `while the user clicks the pad the fingertip's taps are left to it`() {
        filter.accept(By.PAD, 1000, 100f, 800f)
        assertEquals(false, filter.accept(By.FINGERTIP, 2000, 300f, 800f, padReaches = true))
        assertEquals(true, filter.accept(By.FINGERTIP, 2000, 300f, 800f, padReaches = true, isSlide = true))
    }

    @Test
    fun `a click some time after its touch was taken as a tap is not a second one, but the next click is`() {
        assertEquals(true, filter.accept(By.FINGERTIP, 1000, 500f, 1040f))
        assertEquals(false, filter.accept(By.PAD, 1900, 505f, 1040f))
        assertEquals(true, filter.accept(By.PAD, 2100, 505f, 1040f))
    }

    @Test
    fun `while the user clicks the pad the system's touch of the hand is left to it too`() {
        filter.accept(By.PAD, 1000, 100f, 800f)
        assertEquals(false, filter.accept(By.HAND, 2000, 300f, 800f, padReaches = true))
    }

    @Test
    fun `a click right after a slide that was taken away counts`() {
        filter.accept(By.FINGERTIP, 1000, 500f, 1040f, isSlide = true)
        filter.forgetLast()
        assertEquals(true, filter.accept(By.PAD, 1300, 510f, 1040f))
    }

    @Test
    fun `the fingertip taps again when the pad's clicks cannot reach or have stopped`() {
        filter.accept(By.PAD, 1000, 100f, 800f)
        assertEquals(true, filter.accept(By.FINGERTIP, 2000, 300f, 800f, padReaches = false))
        assertEquals(true, filter.accept(By.FINGERTIP, 1000 + PressFilter.PAD_TRUSTED_MS, 100f, 800f, padReaches = true))
    }
}
