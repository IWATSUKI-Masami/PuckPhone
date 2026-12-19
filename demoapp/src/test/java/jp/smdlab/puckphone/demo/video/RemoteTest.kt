package jp.smdlab.puckphone.demo.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteTest {

    @Test
    fun `times read as minutes and seconds, or hours when long`() {
        assertEquals("0:00", TimeText.format(0))
        assertEquals("1:05", TimeText.format(65_400))
        assertEquals("1:02:03", TimeText.format(3_723_000))
        assertEquals("0:00", TimeText.format(-5))
    }

    @Test
    fun `chapters split the video evenly and the current one is found`() {
        val starts = Chapters.starts(durationMs = 100_000, count = 4)
        assertEquals(listOf(0L, 25_000L, 50_000L, 75_000L), starts)
        assertEquals(0, Chapters.indexAt(starts, 0))
        assertEquals(1, Chapters.indexAt(starts, 25_000))
        assertEquals(3, Chapters.indexAt(starts, 99_999))
    }

    @Test
    fun `an unknown length has no chapters`() {
        assertEquals(emptyList<Long>(), Chapters.starts(durationMs = 0, count = 4))
        assertEquals(-1, Chapters.indexAt(emptyList(), 10))
    }

    @Test
    fun `fine scrubbing moves a fixed time per width, from where it started`() {
        val scrub = Scrub(startX = 0.5f, startPositionMs = 60_000)
        // a quarter of the width to the right: a quarter of the scrub span
        assertEquals(60_000L + Scrub.MS_PER_WIDTH / 4, scrub.positionAt(0.75f, durationMs = 600_000))
        assertEquals(60_000L - Scrub.MS_PER_WIDTH / 2, scrub.positionAt(0.0f, durationMs = 600_000))
    }

    @Test
    fun `scrubbing stays inside the video`() {
        val scrub = Scrub(startX = 0.5f, startPositionMs = 1_000)
        assertEquals(0L, scrub.positionAt(0f, durationMs = 600_000))
        assertEquals(10_000L, Scrub(0.5f, 9_000).positionAt(1f, durationMs = 10_000))
    }

    @Test
    fun `the seek bar maps its width to the whole video`() {
        assertEquals(0f, RemoteLayout.barFraction(0f), 0f)
        assertEquals(0.5f, RemoteLayout.barFraction(0.5f), 1e-6f)
        assertEquals(1f, RemoteLayout.barFraction(1f), 0f)
    }

    @Test
    fun `each control is found where it is drawn`() {
        val y = { r: ClosedFloatingPointRange<Float> -> (r.start + r.endInclusive) / 2 }
        assertEquals(RemoteHit.SeekBar, RemoteLayout.hitAt(0.5f, y(RemoteLayout.BAR_ROW)))
        assertEquals(RemoteHit.PlayPause, RemoteLayout.hitAt(0.5f, y(RemoteLayout.BUTTON_ROW)))
        assertEquals(RemoteHit.Skip(-RemoteLayout.SKIP_MS), RemoteLayout.hitAt(0.3f, y(RemoteLayout.BUTTON_ROW)))
        assertEquals(RemoteHit.Skip(RemoteLayout.SKIP_MS), RemoteLayout.hitAt(0.7f, y(RemoteLayout.BUTTON_ROW)))
        assertEquals(RemoteHit.Video(-1), RemoteLayout.hitAt(0.05f, y(RemoteLayout.BUTTON_ROW)))
        assertEquals(RemoteHit.Video(1), RemoteLayout.hitAt(0.95f, y(RemoteLayout.BUTTON_ROW)))
        assertEquals(RemoteHit.ScrubPad, RemoteLayout.hitAt(0.5f, y(RemoteLayout.PAD_ROW)))
        assertEquals(RemoteHit.Volume, RemoteLayout.hitAt(0.5f, y(RemoteLayout.VOLUME_ROW)))
        assertEquals(RemoteHit.Chapter(0), RemoteLayout.hitAt(0.01f, y(RemoteLayout.CHAPTER_ROW)))
        assertEquals(RemoteHit.Chapter(RemoteLayout.CHAPTERS - 1), RemoteLayout.hitAt(0.99f, y(RemoteLayout.CHAPTER_ROW)))
    }

    @Test
    fun `the header and gaps are not controls`() {
        assertNull(RemoteLayout.hitAt(0.5f, 0.02f))
        assertNull(RemoteLayout.hitAt(0.5f, 1.5f))
    }
}
