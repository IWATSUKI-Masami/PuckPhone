package jp.smdlab.puckphone.host

import jp.smdlab.puckphone.host.FingerStroke.Out
import org.junit.Assert.assertEquals
import org.junit.Test

class FingerStrokeTest {

    @Test
    fun `a press that stays still is a tap once the time to decide has passed`() {
        val s = FingerStroke(dragPx = 50f, decideMs = 250)
        assertEquals(emptyList<Out>(), s.press(0, 100f, 200f))
        assertEquals(emptyList<Out>(), s.frame(100, 110f, 205f))
        assertEquals(listOf(Out.Tap(112f, 204f)), s.frame(260, 112f, 204f)) // where it settled
        assertEquals(emptyList<Out>(), s.frame(400, 300f, 204f)) // decided: no slide after
        assertEquals(emptyList<Out>(), s.release())
    }

    @Test
    fun `a press lifted before the time to decide is a tap`() {
        val s = FingerStroke(dragPx = 50f, decideMs = 250)
        s.press(0, 100f, 200f)
        s.frame(100, 140f, 200f)
        assertEquals(listOf(Out.Tap(140f, 200f)), s.release()) // the key it was last over
    }

    @Test
    fun `a press that moves far soon is a slide from where it began, lifted with the finger`() {
        val s = FingerStroke(dragPx = 50f, decideMs = 250)
        s.press(0, 100f, 600f)
        assertEquals(listOf(Out.Down(100f, 600f), Out.Move(100f, 540f)), s.frame(100, 100f, 540f))
        assertEquals(listOf(Out.Move(100f, 400f)), s.frame(700, 100f, 400f))
        assertEquals(emptyList<Out>(), s.frame(720, null, null))
        assertEquals(emptyList<Out>(), s.frame(740, 100f, 400f)) // not moved: nothing sent again
        assertEquals(listOf(Out.Up(100f, 400f)), s.release())
        assertEquals(emptyList<Out>(), s.release())
    }

    @Test
    fun `a new press lifts a slide left down`() {
        val s = FingerStroke(dragPx = 50f, decideMs = 250)
        s.press(0, 100f, 600f)
        s.frame(100, 100f, 500f)
        assertEquals(listOf(Out.Up(100f, 500f)), s.press(2000, 300f, 300f))
        assertEquals(listOf(Out.Tap(300f, 300f)), s.release())
    }
}
