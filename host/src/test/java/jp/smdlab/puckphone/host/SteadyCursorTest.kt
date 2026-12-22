package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyCursorTest {

    private val frameMs = 16L

    @Test
    fun `the shake of a still finger is much reduced`() {
        val steady = SteadyCursor()
        val shown = (0 until 120).map { i -> steady.next(i * frameMs, 300f + if (i % 2 == 0) 15f else -15f, 900f).first }
        val settled = shown.drop(60)
        assertTrue("shake ${settled.max() - settled.min()}", settled.max() - settled.min() < 10f)
        assertEquals(300f, settled.average().toFloat(), 3f)
    }

    @Test
    fun `a finger moved to another key is there within a third of a second`() {
        val steady = SteadyCursor()
        repeat(30) { steady.next(it * frameMs, 100f, 900f) }
        // 200 px in about 160 ms, then still
        val path = (1..10).map { 100f + 20f * it } + List(20) { 300f }
        val shown = path.mapIndexed { i, x -> steady.next((30 + i) * frameMs, x, 900f).first }
        assertEquals(300f, shown.last(), 12f)
    }

    @Test
    fun `a finger that comes back starts where it is`() {
        val steady = SteadyCursor()
        steady.next(0, 100f, 100f)
        steady.reset()
        assertEquals(400f to 500f, steady.next(16, 400f, 500f))
        assertEquals(50f to 60f, steady.next(1000, 50f, 60f)) // not seen for a while
    }
}
