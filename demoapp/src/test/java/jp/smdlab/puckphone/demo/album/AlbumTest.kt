package jp.smdlab.puckphone.demo.album

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumTest {

    // --- gestures

    private fun gesture(vararg points: Triple<Long, Float, Float>): Gesture {
        var g = GestureTracker().down(points[0].first, points[0].second, points[0].third)
        for (p in points.drop(1).dropLast(1)) g = g.move(p.first, p.second, p.third)
        val last = points.last()
        return g.up(last.first, last.second, last.third)
    }

    @Test
    fun `a short touch that does not move is a tap`() {
        assertEquals(Gesture.Tap(0.5f, 0.5f), gesture(Triple(0, 0.5f, 0.5f), Triple(120, 0.505f, 0.5f)))
    }

    @Test
    fun `a quick push upward is a flick up`() {
        val g = gesture(Triple(0, 0.5f, 0.7f), Triple(40, 0.5f, 0.6f), Triple(80, 0.5f, 0.45f))
        assertEquals(Gesture.FlickUp, g)
    }

    @Test
    fun `a quick pull downward is a flick down`() {
        val g = gesture(Triple(0, 0.5f, 0.3f), Triple(40, 0.5f, 0.4f), Triple(80, 0.5f, 0.55f))
        assertEquals(Gesture.FlickDown, g)
    }

    @Test
    fun `a slow slide is a drag, not a flick`() {
        val g = gesture(Triple(0, 0.5f, 0.7f), Triple(400, 0.5f, 0.6f), Triple(800, 0.5f, 0.45f))
        assertEquals(Gesture.Drag, g)
    }

    @Test
    fun `a slide that stops before lifting is not a flick`() {
        // fast at first, then the thumb rests: only the last moments count
        val g = gesture(Triple(0, 0.5f, 0.7f), Triple(60, 0.5f, 0.45f), Triple(400, 0.5f, 0.45f))
        assertEquals(Gesture.Drag, g)
    }

    // --- grid

    @Test
    fun `the grid finds the item under the finger, with the scroll`() {
        val grid = AlbumGrid(widthPx = 300f, columns = 3, topPx = 100f)
        assertEquals(0, grid.indexAt(10f, 110f, scrollPx = 0f, count = 9))
        assertEquals(4, grid.indexAt(150f, 250f, scrollPx = 0f, count = 9))
        assertEquals(7, grid.indexAt(150f, 250f, scrollPx = 100f, count = 9))
        assertNull(grid.indexAt(150f, 50f, scrollPx = 0f, count = 9)) // the title
        assertNull(grid.indexAt(150f, 450f, scrollPx = 0f, count = 9)) // past the last row
    }

    @Test
    fun `the grid cannot be scrolled past its ends`() {
        val grid = AlbumGrid(widthPx = 300f, columns = 3, topPx = 100f)
        assertEquals(0f, grid.clampScroll(-50f, count = 9, viewHeightPx = 400f), 0f)
        // 3 rows of 100 px under a 100 px title in a 400 px view: all visible, no scroll
        assertEquals(0f, grid.clampScroll(80f, count = 9, viewHeightPx = 400f), 0f)
        // 5 rows: 500 + 100 - 400 = 200 px of scroll
        assertEquals(200f, grid.clampScroll(999f, count = 15, viewHeightPx = 400f), 0f)
    }

    // --- what the album does

    private val photo = AlbumItem.Photo(id = 1L, title = "photo")
    private val model = AlbumItem.Model("house", "家", "models/house.glb", puckSizeM = 0.06f, spaceSizeM = 0.6f)
    private val album = AlbumState(items = listOf(photo, model))

    @Test
    fun `tapping a photo opens it on the puck`() {
        val (s, effects) = album.tap(0)
        assertEquals(0, s.focused)
        assertEquals(emptyList<AlbumEffect>(), effects)
    }

    @Test
    fun `tapping a model stands it on the puck`() {
        val (s, effects) = album.tap(1)
        assertEquals(1, s.focused)
        assertEquals(listOf(AlbumEffect.ShowModel(model, AlbumEffect.Where.PUCK)), effects)
    }

    @Test
    fun `flicking a photo up sends it into space`() {
        val (s, effects) = album.tap(0).first.flickUp()
        assertEquals(true, s.isOut)
        assertEquals(listOf(AlbumEffect.ShowInSpace(photo), AlbumEffect.PopOut), effects)
    }

    @Test
    fun `flicking a model up sends it into space at full size`() {
        val (s, effects) = album.tap(1).first.flickUp()
        assertEquals(true, s.isOut)
        assertEquals(listOf(AlbumEffect.ShowModel(model, AlbumEffect.Where.SPACE)), effects)
    }

    @Test
    fun `flicking down brings it back`() {
        val (s, effects) = album.tap(1).first.flickUp().first.flickDown()
        assertEquals(false, s.isOut)
        assertEquals(listOf(AlbumEffect.ShowModel(model, AlbumEffect.Where.PUCK)), effects)
        val (p, pe) = album.tap(0).first.flickUp().first.flickDown()
        assertEquals(false, p.isOut)
        assertEquals(listOf(AlbumEffect.ShowInSpace(null)), pe)
    }

    @Test
    fun `going back to the list takes the model away but leaves a photo in space`() {
        val (s, effects) = album.tap(1).first.back()
        assertNull(s.focused)
        assertEquals(listOf(AlbumEffect.HideModel), effects)
        val (p, pe) = album.tap(0).first.flickUp().first.back()
        assertNull(p.focused)
        assertEquals(emptyList<AlbumEffect>(), pe)
    }

    @Test
    fun `a photo sent to space stays there after going back, and opens as out`() {
        val (grid, _) = album.tap(0).first.flickUp().first.back()
        assertEquals(photo, grid.inSpace)
        val (opened, _) = grid.tap(0)
        assertEquals(true, opened.isOut)
        val (down, effects) = opened.flickDown()
        assertNull(down.inSpace)
        assertEquals(listOf(AlbumEffect.ShowInSpace(null)), effects)
    }

    @Test
    fun `a model going out leaves the photo in space alone`() {
        val (s, _) = album.tap(0).first.flickUp().first.back().first.tap(1).first.flickUp()
        assertEquals(photo, s.inSpace)
    }

    @Test
    fun `a long wiggle that comes back is not a tap`() {
        var g = GestureTracker().down(0, 0.5f, 0.5f)
        for (i in 1..40) g = g.move(i * 5L, 0.5f + if (i % 2 == 0) 0.1f else -0.1f, 0.5f)
        assertEquals(Gesture.Drag, g.up(250, 0.5f, 0.5f))
    }

    @Test
    fun `flicks without an open item do nothing`() {
        assertEquals(album to emptyList<AlbumEffect>(), album.flickUp())
        assertEquals(album to emptyList<AlbumEffect>(), album.flickDown())
    }
}
