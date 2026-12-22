package jp.smdlab.puckphone.demo.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTest {

    private val keys = KeyboardLayout.QWERTY

    @Test
    fun `the layout fills the keyboard without overlapping keys`() {
        keys.forEach { k -> assertTrue("${k.label} inside", k.left >= 0f && k.right <= 1f && k.top >= 0f && k.bottom <= 1f) }
        for (a in keys) for (b in keys) if (a !== b) {
            val overlap = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
            assertTrue("${a.label} and ${b.label} overlap", !overlap)
        }
    }

    @Test
    fun `a point finds the key under it`() {
        assertEquals("q", KeyboardLayout.keyAt(keys, 0.05f, 0.1f)?.label)
        assertEquals("p", KeyboardLayout.keyAt(keys, 0.95f, 0.1f)?.label)
        assertEquals(KeyAction.Space, KeyboardLayout.keyAt(keys, 0.5f, 0.9f)?.action)
    }

    @Test
    fun `a point in the gap at the end of a short row finds the nearest key`() {
        assertEquals("a", KeyboardLayout.keyAt(keys, 0.01f, 0.37f)?.label)
    }

    @Test
    fun `a point far outside the keyboard finds nothing`() {
        assertNull(KeyboardLayout.keyAt(keys, 0.5f, 1.5f))
    }

    @Test
    fun `a key is typed when the finger lifts, where it lifts`() {
        val down = KeyTracker().down(1, 0.05f, 0.1f) // q
        assertEquals("q", down.pressed[1]?.label)
        val slid = down.move(1, 0.15f, 0.1f) // slid to w
        val (after, typed) = slid.up(1, 0.15f, 0.1f)
        assertEquals("w", typed?.label)
        assertTrue(after.pressed.isEmpty())
    }

    @Test
    fun `a tap on the backspace takes the last letter away`() {
        val x = 503f / 540 // where the finger was over it on the device (2026-12-22), about its middle
        val (_, typed) = KeyTracker().down(0, x, 0.63f).up(0, x, 0.63f)
        assertEquals(KeyAction.Backspace, typed?.action)
        val e = "ka".fold(TextEditor()) { ed, c -> ed.apply(KeyAction.Type(c)) }
        assertEquals("", e.apply(checkNotNull(typed).action).display)
    }

    @Test
    fun `two thumbs are tracked apart`() {
        val t = KeyTracker().down(1, 0.05f, 0.1f).down(2, 0.95f, 0.1f)
        val (afterRight, right) = t.up(2, 0.95f, 0.1f)
        assertEquals("p", right?.label)
        assertEquals("q", afterRight.pressed[1]?.label)
    }

    @Test
    fun `a finger that did not land on the keyboard types nothing`() {
        val (_, typed) = KeyTracker().up(7, 0.05f, 0.1f)
        assertNull(typed)
    }

    @Test
    fun `typing minna key by key gives minna in kana`() {
        val e = "minna".fold(TextEditor()) { ed, c -> ed.apply(KeyAction.Type(c)) }
        assertEquals("みんな", e.display)
    }

    @Test
    fun `shift does not stay on after a letter in kana mode`() {
        val e = TextEditor().apply(KeyAction.Shift).apply(KeyAction.Type('a'))
        assertTrue(!e.shift)
    }

    @Test
    fun `kana mode turns romaji into hiragana as you type`() {
        val e = "konnnitiha".fold(TextEditor()) { ed, c -> ed.apply(KeyAction.Type(c)) }
        assertEquals("こんにちは", e.display)
    }

    @Test
    fun `the unfinished romaji is shown and can be deleted first`() {
        val e = "kak".fold(TextEditor()) { ed, c -> ed.apply(KeyAction.Type(c)) }
        assertEquals("かk", e.display)
        assertEquals("か", e.apply(KeyAction.Backspace).display)
        assertEquals("", e.apply(KeyAction.Backspace).apply(KeyAction.Backspace).display)
    }

    @Test
    fun `space and enter finish a lone n`() {
        val e = "kan".fold(TextEditor()) { ed, c -> ed.apply(KeyAction.Type(c)) }
        assertEquals("かん ", e.apply(KeyAction.Space).display)
        assertEquals("かん\n", e.apply(KeyAction.Enter).display)
    }

    @Test
    fun `ABC mode types letters and shift makes one capital`() {
        val e = TextEditor().apply(KeyAction.ToggleKana)
            .apply(KeyAction.Shift).apply(KeyAction.Type('a')).apply(KeyAction.Type('b'))
        assertEquals("Ab", e.display)
    }
}
