package jp.smdlab.puckphone.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppChoiceTest {
    private val apps = listOf("a/a.Maze", "b/b.Memo", "c/c.Level")

    @Test
    fun `the app asked for is chosen whichever was shown`() = assertEquals(2, AppChoice.index(apps, "c/c.Level", current = 0))

    @Test
    fun `an app that is not installed is not replaced by another`() = assertNull(AppChoice.index(apps, "d/d.Gone", current = 1))

    @Test
    fun `with none asked for the turn goes round`() {
        assertEquals(1, AppChoice.index(apps, null, current = 1))
        assertEquals(0, AppChoice.index(apps, null, current = 3))
    }

    @Test
    fun `with no app installed there is no choice`() {
        assertNull(AppChoice.index(emptyList(), null, current = 0))
        assertNull(AppChoice.index(emptyList(), "a/a.Maze", current = 0))
    }
}
