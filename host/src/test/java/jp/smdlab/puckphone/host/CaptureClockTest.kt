package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureClockTest {
    private val ms = 1_000_000L

    @Test
    fun `a realtime stamp is kept as it is`() =
        assertEquals(9_950 * ms, CaptureClock.taken(9_950 * ms, true, 10_000 * ms, 4_000 * ms))

    @Test
    fun `a monotonic stamp is moved by the time slept`() =
        assertEquals(9_950 * ms, CaptureClock.taken(3_950 * ms, false, 10_000 * ms, 4_000 * ms))

    @Test
    fun `a stamp on another clock is refused`() {
        assertNull(CaptureClock.taken(3_950 * ms, true, 10_000 * ms, 4_000 * ms))
        assertNull(CaptureClock.taken(10_001 * ms, true, 10_000 * ms, 4_000 * ms))
    }
}
