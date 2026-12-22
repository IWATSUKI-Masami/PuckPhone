package jp.smdlab.puckphone.host

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

class FilmPatternTest {
    @Test
    fun `the face lies on the image, its top at the image's top and its back in the puck`() {
        // An image flat on a desk at the world's axes: x right, y up out of it, z towards the viewer (its bottom)
        val image = Rigid(Rigid.IDENTITY.rotation, doubleArrayOf(0.1, 0.7, -0.4))
        val face = FilmPattern.faceToWorld(image)
        assertArrayEquals(doubleArrayOf(0.1, 0.7, -0.4), face.apply(doubleArrayOf(0.0, 0.0, 0.0)), EPS)
        assertArrayEquals("right edge", doubleArrayOf(0.129, 0.7, -0.4), face.apply(doubleArrayOf(0.029, 0.0, 0.0)), EPS)
        assertArrayEquals("TOP is away from the viewer", doubleArrayOf(0.1, 0.7, -0.465), face.apply(doubleArrayOf(0.0, -0.065, 0.0)), EPS)
        assertArrayEquals("into the puck is down", doubleArrayOf(0.1, 0.69, -0.4), face.apply(doubleArrayOf(0.0, 0.0, 0.01)), EPS)
    }

    @Test
    fun `the face turns with the image`() {
        val h = sqrt(0.5)
        // Stood up: a quarter turn about x takes the image's y (out of it) to the viewer
        val face = FilmPattern.faceToWorld(Rigid.fromQuaternion(h, 0.0, 0.0, h, DoubleArray(3)))
        assertArrayEquals("TOP is up", doubleArrayOf(0.0, 0.065, 0.0), face.apply(doubleArrayOf(0.0, -0.065, 0.0)), EPS)
        assertArrayEquals("the face looks at the viewer", doubleArrayOf(0.0, 0.0, 0.01), face.apply(doubleArrayOf(0.0, 0.0, -0.01)), EPS)
    }

    @Test
    fun `every pattern has its image`() {
        assertEquals(2, FilmPattern.entries.size)
        FilmPattern.entries.forEach { assertTrue(it.file, File("../docs/film_patterns/${it.file}").isFile) }
    }

    private companion object {
        const val EPS = 1e-9
        const val OWN = 2
    }

    @Test
    fun `the starry film is the puck's, and no cover takes its place`() {
        val starry = FilmPattern.STARRY.ordinal
        val terrazzo = FilmPattern.TERRAZZO.ordinal
        assertEquals(starry, PatternTracker.puckFilm(listOf(terrazzo, starry), followed = terrazzo))
        assertEquals(null, PatternTracker.puckFilm(listOf(terrazzo), followed = starry))
        assertEquals(terrazzo, PatternTracker.puckFilm(listOf(terrazzo), followed = null))
        assertEquals(null, PatternTracker.puckFilm(emptyList(), followed = null))
    }

    @Test
    fun `the user's own film is the puck's, and stays it`() {
        val starry = FilmPattern.STARRY.ordinal
        val terrazzo = FilmPattern.TERRAZZO.ordinal
        assertEquals(OWN, PatternTracker.puckFilm(listOf(terrazzo, OWN), followed = null))
        assertEquals("instead of the cover's", OWN, PatternTracker.puckFilm(listOf(terrazzo, OWN), followed = terrazzo))
        assertEquals("another in view", OWN, PatternTracker.puckFilm(listOf(starry, OWN), followed = OWN))
        assertEquals("hidden", null, PatternTracker.puckFilm(listOf(starry, terrazzo), followed = OWN))
    }

    @Test
    fun `the terrazzo film is a cover's only beside the starry one`() {
        assertEquals(FilmPattern.TERRAZZO.ordinal, PatternTracker.coverFilm(FilmPattern.STARRY.ordinal))
        assertEquals(null, PatternTracker.coverFilm(FilmPattern.TERRAZZO.ordinal))
        assertEquals("beside the user's own too", FilmPattern.TERRAZZO.ordinal, PatternTracker.coverFilm(2))
        assertEquals(null, PatternTracker.coverFilm(null))
    }
}
