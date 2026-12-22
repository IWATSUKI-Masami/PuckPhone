package jp.smdlab.puckphone.host

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A grey image, 0 black .. 255 white, row by row. */
class Grey(val width: Int, val height: Int, val values: FloatArray) {
    init {
        require(values.size == width * height) { "${values.size} values for $width x $height" }
    }

    operator fun get(x: Int, y: Int): Float = values[y * width + x]

    /** Each [side] x [side] block's mean; what is left over at the right and the bottom is dropped. */
    fun reduced(side: Int): Grey {
        val w = width / side
        val h = height / side
        return Grey(w, h, FloatArray(w * h) { i ->
            var sum = 0f
            for (y in 0 until side) for (x in 0 until side) sum += this[i % w * side + x, i / w * side + y]
            sum / (side * side)
        })
    }

    /** Each pixel's mean with those up to [reach] away; past the edges the edge's own value goes on. */
    fun blurred(reach: Int): Grey {
        val rows = FloatArray(values.size)
        val out = FloatArray(values.size)
        val n = 2 * reach + 1
        for (y in 0 until height) for (x in 0 until width) {
            var sum = 0f
            for (d in -reach..reach) sum += this[(x + d).coerceIn(0, width - 1), y]
            rows[y * width + x] = sum / n
        }
        for (y in 0 until height) for (x in 0 until width) {
            var sum = 0f
            for (d in -reach..reach) sum += rows[(y + d).coerceIn(0, height - 1) * width + x]
            out[y * width + x] = sum / n
        }
        return Grey(width, height, out)
    }

    /** Without its slow changes of light and dark: what is left tells one place from another. */
    fun withoutShading(): Grey {
        val slow = blurred(SHADING_REACH)
        return Grey(width, height, FloatArray(values.size) { values[it] - slow.values[it] })
    }

    fun turnedHalf(): Grey = Grey(width, height, FloatArray(values.size) { values[values.size - 1 - it] })

    fun variance(): Double {
        val mean = values.fold(0.0) { sum, v -> sum + v } / values.size
        return values.fold(0.0) { sum, v -> sum + (v - mean) * (v - mean) } / values.size
    }

    /** How alike this and [other], moved by ([dx], [dy]), are where they overlap: 1 the same, 0 not at all. */
    fun likeness(other: Grey, dx: Int, dy: Int): Double {
        var n = 0
        var a = 0.0
        var b = 0.0
        var aa = 0.0
        var bb = 0.0
        var ab = 0.0
        for (y in max(0, dy) until min(height, other.height + dy)) {
            for (x in max(0, dx) until min(width, other.width + dx)) {
                val p = this[x, y].toDouble()
                val q = other[x - dx, y - dy].toDouble()
                n++
                a += p
                b += q
                aa += p * p
                bb += q * q
                ab += p * q
            }
        }
        if (n == 0) return 0.0
        val spread = sqrt(max(0.0, aa - a * a / n) * max(0.0, bb - b * b / n))
        return if (spread < FLAT * n) 0.0 else (ab - a * b / n) / spread
    }

    private companion object {
        /** In px, 6 mm at the 1 px/mm it is used at. */
        const val SHADING_REACH = 6
        const val FLAT = 1e-6
    }
}

/**
 * How well a pattern can be expected to be tracked on the puck, from its image alone. The system gives no such value, so
 * the limits come from trying 30 patterns in simulated camera views (12-22): how many views each was found in by matching
 * its features. The system's own tracking may differ; only trying the printed film tells for sure.
 */
data class PatternQuality(
    /** The share of the face (of 4 x 9 cells) with corners to hold on to. */
    val cover: Double,
    /** How alike the pattern is to itself moved: 1 for a repeating one, whose place cannot be told. */
    val repeat: Double,
    /** How alike it is to itself upside down: 1 when TOP cannot be told. */
    val symmetry: Double,
    /** The share of its contrast in parts of a millimetre and up; the glasses' camera does not see finer ones. */
    val coarse: Double,
    /** Its light and dark, as a standard deviation of 0..255. */
    val contrast: Double,
) {
    enum class Verdict(val label: String) {
        GOOD("◎ 追いやすい"),
        FAIR("△ 追えるが、見失いやすい"),
        POOR("× 追いにくい"),
    }

    /** One thing wrong with the pattern, and how to better it. */
    data class Fault(val isSevere: Boolean, val advice: String)

    val faults: List<Fault> = listOfNotNull(
        fault(cover < COVER_FAIR, cover < COVER_POOR, "模様や角の少ない所が広い。面全体にくっきりした模様がある画像にする"),
        fault(repeat > REPEAT_FAIR, repeat > REPEAT_POOR, "同じ模様が繰り返している。場所ごとに違う模様にする"),
        fault(symmetry > SYMMETRY_FAIR, symmetry > SYMMETRY_POOR, "上下を逆にしても同じに見える。上と下で違う模様にする"),
        fault(coarse < COARSE_FAIR, coarse < COARSE_POOR, "模様が細かすぎる。拡大して、1.5 mm 以上の模様にする"),
        fault(contrast < CONTRAST_FAIR, false, "明暗の差が小さい。もっとはっきりした画像にする"),
    )

    val verdict: Verdict = when {
        faults.any { it.isSevere } -> Verdict.POOR
        faults.isNotEmpty() -> Verdict.FAIR
        else -> Verdict.GOOD
    }

    companion object {
        /** The images are at 10 px/mm, as [FilmPattern]'s. */
        const val PX_PER_MM = 10
        const val WIDTH_PX = 600
        const val HEIGHT_PX = 1330

        /** From here two patterns are taken for one another. */
        const val SAME_LIKENESS = 0.6

        private const val COVER_FAIR = 0.7
        private const val COVER_POOR = 0.15
        private const val REPEAT_FAIR = 0.6
        private const val REPEAT_POOR = 0.9
        private const val SYMMETRY_FAIR = 0.6
        private const val SYMMETRY_POOR = 0.85
        private const val COARSE_FAIR = 0.4
        private const val COARSE_POOR = 0.3
        private const val CONTRAST_FAIR = 25.0

        private const val CELLS_ACROSS = 4
        private const val CELLS_DOWN = 9
        private const val CORNERS_IN_CELL = 2
        /** The weaker of a corner's two gradients, squared, summed over 5 x 5 px and divided by 25. */
        private const val CORNER_STRENGTH = 25f
        /** A move shorter than this is no repeat, only a smooth pattern (mm). */
        private const val REPEAT_FROM_MM = 6
        /** How far off a pattern may be cut or stuck (mm). */
        private const val PLAY_MM = 4

        private fun fault(isWrong: Boolean, isSevere: Boolean, advice: String) = if (isWrong) Fault(isSevere, advice) else null

        fun of(image: Grey): PatternQuality {
            require(image.width == WIDTH_PX && image.height == HEIGHT_PX) { "${image.width} x ${image.height}" }
            val atMm = image.reduced(PX_PER_MM)
            val shapes = atMm.withoutShading()
            return PatternQuality(
                cover = cover(image.reduced(PX_PER_MM / 2), atMm),
                repeat = repeat(shapes),
                symmetry = likeness(shapes, shapes.turnedHalf()),
                coarse = atMm.variance() / max(1.0, image.variance()),
                contrast = sqrt(atMm.variance()),
            )
        }

        /** How alike two patterns' images are, wherever within [PLAY_MM] they lie best. */
        fun likenessOf(a: Grey, b: Grey): Double =
            likeness(a.reduced(PX_PER_MM).withoutShading(), b.reduced(PX_PER_MM).withoutShading())

        private fun likeness(a: Grey, b: Grey): Double =
            (-PLAY_MM..PLAY_MM).maxOf { dy -> (-PLAY_MM..PLAY_MM).maxOf { dx -> a.likeness(b, dx, dy) } }

        /** Moved by up to half its size, the other half being the same moves the other way. */
        private fun repeat(shapes: Grey): Double {
            var most = 0.0
            for (dy in 0..shapes.height / 2) for (dx in -shapes.width / 2..shapes.width / 2) {
                if (dx * dx + dy * dy < REPEAT_FROM_MM * REPEAT_FROM_MM || (dy == 0 && dx < 0)) continue
                most = max(most, shapes.likeness(shapes, dx, dy))
            }
            return most
        }

        /** A cell counts by its corners at either size: small sharp ones, or a photo's large soft ones. */
        private fun cover(vararg sizes: Grey): Double {
            val perSize = sizes.map(::cornersInCells)
            return (0 until CELLS_ACROSS * CELLS_DOWN).count { cell -> perSize.any { it[cell] >= CORNERS_IN_CELL } } /
                (CELLS_ACROSS * CELLS_DOWN).toDouble()
        }

        private fun cornersInCells(sharp: Grey): IntArray {
            val g = sharp.blurred(1).blurred(1) // as the camera's
            val strength = cornerStrength(g)
            val cells = IntArray(CELLS_ACROSS * CELLS_DOWN)
            for (y in EDGE until g.height - EDGE) for (x in EDGE until g.width - EDGE) {
                val s = strength[y * g.width + x]
                if (s <= CORNER_STRENGTH || !isPeak(strength, g.width, x, y, s)) continue
                cells[y * CELLS_DOWN / g.height * CELLS_ACROSS + x * CELLS_ACROSS / g.width]++
            }
            return cells
        }

        private const val EDGE = 3
        private const val WINDOW = 2

        private fun isPeak(strength: FloatArray, width: Int, x: Int, y: Int, s: Float): Boolean {
            for (dy in -WINDOW..WINDOW) for (dx in -WINDOW..WINDOW) if (strength[(y + dy) * width + x + dx] > s) return false
            return true
        }

        /** The smaller eigenvalue of the gradients around each pixel (Shi and Tomasi's); 0 near the edges. */
        private fun cornerStrength(g: Grey): FloatArray {
            val out = FloatArray(g.values.size)
            for (y in EDGE until g.height - EDGE) for (x in EDGE until g.width - EDGE) {
                var xx = 0f
                var xy = 0f
                var yy = 0f
                for (v in y - WINDOW..y + WINDOW) for (u in x - WINDOW..x + WINDOW) {
                    val gx = (g[u + 1, v] - g[u - 1, v]) / 2
                    val gy = (g[u, v + 1] - g[u, v - 1]) / 2
                    xx += gx * gx
                    xy += gx * gy
                    yy += gy * gy
                }
                val n = (2 * WINDOW + 1) * (2 * WINDOW + 1)
                val half = (xx - yy) / 2
                out[y * g.width + x] = ((xx + yy) / 2 - sqrt(half * half + xy * xy)) / n
            }
            return out
        }
    }
}

/** The part of a picture that goes on the film: it fills the frame, enlarged [zoom] times and moved by [x] and [y] (0..1). */
data class PatternCrop(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /** Left, top, width and height in the picture's px. */
    fun within(width: Int, height: Int): FloatArray {
        val scale = max(PatternQuality.WIDTH_PX / width.toFloat(), PatternQuality.HEIGHT_PX / height.toFloat()) * max(1f, zoom)
        val w = min(width.toFloat(), PatternQuality.WIDTH_PX / scale)
        val h = min(height.toFloat(), PatternQuality.HEIGHT_PX / scale)
        return floatArrayOf((width - w) * x.coerceIn(0f, 1f), (height - h) * y.coerceIn(0f, 1f), w, h)
    }
}
