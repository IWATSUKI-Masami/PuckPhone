package jp.smdlab.puckphone.host

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CustomPatternsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val folder by lazy { File(temp.root, "patterns") }
    private val patterns by lazy { CustomPatterns(folder) }

    private fun add(label: String, nowMs: Long = 1000) = patterns.add(label, nowMs) { it.writeText("png") }

    @Test
    fun `none at first, then as added, oldest first`() {
        assertTrue(patterns.list().isEmpty())
        add("海", 2000)
        add("山", 1000)
        assertEquals(listOf("山", "海"), patterns.list().map { it.label })
        assertEquals("png", patterns.list().first().image.readText())
    }

    @Test
    fun `two at the same moment are two`() {
        assertEquals(listOf("1000", "1001"), listOf(add("a").id, add("b").id))
    }

    @Test
    fun `a removed one leaves nothing`() {
        patterns.remove(add("海"))
        assertEquals(0, folder.list()!!.size)
    }

    @Test
    fun `a running tracker can tell that they changed`() {
        val before = CustomPatterns.changes.get()
        val entry = add("海")
        val added = CustomPatterns.changes.get()
        patterns.remove(entry)
        assertTrue(before < added && added < CustomPatterns.changes.get())
    }

    @Test
    fun `one that cannot be written leaves nothing`() {
        assertThrows(IOException::class.java) { patterns.add("海", 1000) { it.writeText("half"); throw IOException("full") } }
        assertEquals(0, folder.list()!!.size)
    }

    @Test
    fun `no more than the most`() {
        repeat(CustomPatterns.MOST) { add("$it") }
        assertTrue(patterns.isFull)
        assertThrows(IllegalStateException::class.java) { add("もう一つ") }
    }

    @Test
    fun `a name is one short line, and never empty`() {
        assertEquals("海と 山", CustomPatterns.cleaned("  海と\n 山 "))
        assertEquals(24, CustomPatterns.cleaned("あ".repeat(99)).length)
        assertEquals("自分の絵柄 1000", add(" \n").label)
    }

    @Test
    fun `a smaller film shows the middle of the frame`() {
        assertArrayEquals(floatArrayOf(8f, 24f, 60f, 133f), PatternSheet.frameAt(10f, 26f, 56f, 129f), 1e-4f)
    }
}
