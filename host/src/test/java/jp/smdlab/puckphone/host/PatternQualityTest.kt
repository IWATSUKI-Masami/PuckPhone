package jp.smdlab.puckphone.host

import jp.smdlab.puckphone.host.PatternQuality.Verdict
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import kotlin.math.sin

class PatternQualityTest {
    private val terrazzo = film("terrazzo.png")

    @Test
    fun `the two films known to track well are good`() {
        FilmPattern.entries.forEach { assertEquals(it.file, Verdict.GOOD, PatternQuality.of(film(it.file)).verdict) }
    }

    @Test
    fun `the values are those the limits were chosen by`() {
        val q = PatternQuality.of(terrazzo) // tools: cover 1.00, repeat 0.19, symmetry 0.08, coarse 0.80, contrast 70.8
        assertEquals(1.0, q.cover, 0.01)
        assertEquals(0.19, q.repeat, 0.02)
        assertEquals(0.08, q.symmetry, 0.02)
        assertEquals(0.80, q.coarse, 0.02)
        assertEquals(70.8, q.contrast, 1.0)
    }

    @Test
    fun `dots in a grid repeat`() = assertPoor("繰り返し", image { x, y -> if (inDot(x % 80 - 40, y % 80 - 40)) 0f else 255f })

    @Test
    fun `lines of waves repeat`() = assertPoor("繰り返し", image { x, y ->
        if ((y + 18 * sin(x / 45.0) + 6500).toInt() % 65 < 14) 200f else 40f
    })

    @Test
    fun `an empty film with a mark in the middle has too little`() =
        assertPoor("少ない所", image { x, y -> if (x in 200..400 && y in 600..700 && (x / 40 + y / 30) % 2 == 0) 0f else 255f })

    @Test
    fun `a plain one has nothing, and does not fail`() = assertPoor("少ない所", image { _, _ -> 128f })

    @Test
    fun `a playing card's is the same upside down`() =
        assertPoor("上下を逆", image { x, y -> if (y < 665) terrazzo[x, y] else terrazzo[599 - x, 1329 - y] })

    @Test
    fun `sand is too fine`() {
        val random = Random(1)
        assertPoor("細かすぎる", image { _, _ -> if (random.nextBoolean()) 0f else 255f })
    }

    @Test
    fun `a faint one is only fair`() {
        val q = PatternQuality.of(image { x, y -> 200 + (terrazzo[x, y] - 200) * 0.2f })
        assertEquals(Verdict.FAIR, q.verdict)
        assertTrue(q.faults.single().advice.contains("明暗"))
    }

    @Test
    fun `half a film's pattern is fair`() {
        val q = PatternQuality.of(image { x, y -> if (y < 665) terrazzo[x, y] else 255f })
        assertEquals(q.toString(), Verdict.FAIR, q.verdict)
    }

    @Test
    fun `a pattern is itself, also cut a little aside, and no other`() {
        val aside = image { x, y -> terrazzo[(x + 20).coerceAtMost(599), (y + 30).coerceAtMost(1329)] }
        assertTrue(PatternQuality.likenessOf(terrazzo, aside) > PatternQuality.SAME_LIKENESS)
        assertTrue(PatternQuality.likenessOf(terrazzo, film("starry.png")) < 0.3)
    }

    @Test
    fun `the crop fills the frame and stays in the picture`() {
        assertArrayEquals("wide: its middle", floatArrayOf(1700f, 0f, 600f, 1330f), PatternCrop().within(4000, 1330), 0.5f)
        assertArrayEquals("tall: moved to its end", floatArrayOf(0f, 1670f, 600f, 1330f), PatternCrop(y = 1f).within(600, 3000), 0.5f)
        assertArrayEquals("enlarged", floatArrayOf(150f, 332.5f, 300f, 665f), PatternCrop(zoom = 2f).within(600, 1330), 0.5f)
        assertArrayEquals("small pictures too", floatArrayOf(0f, 0f, 60f, 133f), PatternCrop(zoom = 0.1f, x = -1f).within(60, 133), 0.5f)
    }

    private fun assertPoor(why: String, image: Grey) {
        val q = PatternQuality.of(image)
        assertEquals(q.toString(), Verdict.POOR, q.verdict)
        assertTrue(q.faults.toString(), q.faults.any { it.isSevere && why in it.advice })
    }

    private fun inDot(x: Int, y: Int) = x * x + y * y < 24 * 24

    private fun image(at: (Int, Int) -> Float) =
        Grey(PatternQuality.WIDTH_PX, PatternQuality.HEIGHT_PX, FloatArray(PatternQuality.WIDTH_PX * PatternQuality.HEIGHT_PX) { at(it % 600, it / 600) })

    private fun film(file: String): Grey {
        val read = ImageIO.read(File("../docs/film_patterns/$file"))
        return image { x, y -> read.raster.getSample(x, y, 0).toFloat() }
    }
}
