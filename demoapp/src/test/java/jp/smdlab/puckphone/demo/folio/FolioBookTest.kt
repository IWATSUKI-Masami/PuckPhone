package jp.smdlab.puckphone.demo.folio

import org.junit.Assert.assertEquals
import org.junit.Test

class FolioBookTest {

    @Test
    fun `the posture follows the opening angle`() {
        assertEquals(Posture.OPEN, Posture.at(180f, Posture.OPEN))
        assertEquals(Posture.STAND, Posture.at(90f, Posture.OPEN))
        assertEquals(Posture.CLOSED, Posture.at(0f, Posture.STAND))
        assertEquals(Posture.OPEN, Posture.at(170f, Posture.CLOSED))
    }

    @Test
    fun `a wobble at a boundary does not flip the posture`() {
        // opening from standing: flat only well past the boundary, and back only well under it
        assertEquals(Posture.STAND, Posture.at(147f, Posture.STAND))
        assertEquals(Posture.OPEN, Posture.at(150f, Posture.STAND))
        assertEquals(Posture.OPEN, Posture.at(143f, Posture.OPEN))
        assertEquals(Posture.STAND, Posture.at(139f, Posture.OPEN))
        assertEquals(Posture.STAND, Posture.at(22f, Posture.STAND))
        assertEquals(Posture.CLOSED, Posture.at(19f, Posture.STAND))
        assertEquals(Posture.CLOSED, Posture.at(28f, Posture.CLOSED))
        assertEquals(Posture.STAND, Posture.at(31f, Posture.CLOSED))
    }

    @Test
    fun `steps stop at the first and the last, and changes are told`() {
        val book = FolioBook()
        var told = 0
        book.addListener { told++ }
        book.move(-1)
        assertEquals(0, book.step)
        assertEquals(0, told)
        book.move(1)
        assertEquals(1, book.step)
        book.move(99)
        assertEquals(book.recipe.steps.lastIndex, book.step)
        assertEquals(2, told)
        book.onFold(170f) // already open
        assertEquals(2, told)
        book.onFold(90f)
        assertEquals(Posture.STAND, book.posture)
        assertEquals(3, told)
    }

    @Test
    fun `a tap on a side or a swipe turns the step, as the posture lays the buttons out`() {
        val w = 600f
        val h = 1300f
        // opened: the bottom row, back on the left half and on the right half; the text above does nothing
        assertEquals(-1, Turn.of(250f, 1200f, 252f, 1202f, w, h, Posture.OPEN))
        assertEquals(1, Turn.of(350f, 1200f, 350f, 1200f, w, h, Posture.OPEN))
        assertEquals(0, Turn.of(550f, 600f, 550f, 600f, w, h, Posture.OPEN))
        // half open: the upper button back, the lower on, the caption nothing
        assertEquals(-1, Turn.of(300f, 300f, 300f, 300f, w, h, Posture.STAND))
        assertEquals(1, Turn.of(300f, 1000f, 300f, 1000f, w, h, Posture.STAND))
        assertEquals(0, Turn.of(300f, 60f, 300f, 60f, w, h, Posture.STAND))
        // a swipe to the right turns on, to the left back; a slow drag is neither
        assertEquals(-1, Turn.of(450f, 600f, 200f, 620f, w, h, Posture.OPEN))
        assertEquals(1, Turn.of(150f, 600f, 400f, 590f, w, h, Posture.STAND))
        assertEquals(0, Turn.of(300f, 300f, 300f, 700f, w, h, Posture.OPEN))
        // closed: nothing
        assertEquals(0, Turn.of(550f, 600f, 550f, 600f, w, h, Posture.CLOSED))
    }
}
