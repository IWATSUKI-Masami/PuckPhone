package jp.smdlab.puckphone.demo.album

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/** Something in the album: a photo from the device, or a 3D model that comes with the app. */
sealed interface AlbumItem {
    val title: String

    /** @param id the photo's MediaStore id */
    data class Photo(val id: Long, override val title: String) : AlbumItem

    /**
     * @param key names the model for the host's cache
     * @param asset the glTF binary in the app's assets
     * @param puckSizeM its largest side when standing on the puck
     * @param spaceSizeM its largest side when out in space (often its real size)
     */
    data class Model(
        val key: String,
        override val title: String,
        val asset: String,
        val puckSizeM: Float,
        val spaceSizeM: Float,
    ) : AlbumItem
}

/** What the album asks of the screens and the host after a gesture. */
sealed interface AlbumEffect {
    enum class Where { PUCK, SPACE }

    data class ShowModel(val model: AlbumItem.Model, val where: Where) : AlbumEffect
    data object HideModel : AlbumEffect
    /** The photo on the space screen; null clears it. */
    data class ShowInSpace(val photo: AlbumItem.Photo?) : AlbumEffect
    /** The host flies the space screen out of the puck. */
    data object PopOut : AlbumEffect
}

/**
 * The album: a grid of items; one opened on the puck; flicked up it goes out into space, flicked
 * down it comes back. A photo goes to the space screen; a model stands on the puck and grows to
 * its real size in space.
 */
data class AlbumState(
    val items: List<AlbumItem>,
    /** The opened item, or null on the grid. */
    val focused: Int? = null,
    /** The opened item is out in space. */
    val isOut: Boolean = false,
    /** The photo on the space screen: it stays there after going back to the grid, until flicked down. */
    val inSpace: AlbumItem.Photo? = null,
) {
    val focusedItem: AlbumItem? get() = focused?.let(items::getOrNull)

    fun tap(index: Int): Pair<AlbumState, List<AlbumEffect>> {
        val item = items.getOrNull(index) ?: return this to emptyList()
        val effects = if (item is AlbumItem.Model) listOf(AlbumEffect.ShowModel(item, AlbumEffect.Where.PUCK)) else emptyList()
        // The photo already in space is "out" when opened again, so it can be flicked back down
        return copy(focused = index, isOut = item == inSpace) to effects
    }

    fun flickUp(): Pair<AlbumState, List<AlbumEffect>> {
        val item = focusedItem
        if (item == null || isOut) return this to emptyList()
        val effects = when (item) {
            is AlbumItem.Photo -> listOf(AlbumEffect.ShowInSpace(item), AlbumEffect.PopOut)
            is AlbumItem.Model -> listOf(AlbumEffect.ShowModel(item, AlbumEffect.Where.SPACE))
        }
        return copy(isOut = true, inSpace = (item as? AlbumItem.Photo) ?: inSpace) to effects
    }

    fun flickDown(): Pair<AlbumState, List<AlbumEffect>> {
        val item = focusedItem
        if (item == null || !isOut) return this to emptyList()
        val effects = when (item) {
            is AlbumItem.Photo -> listOf(AlbumEffect.ShowInSpace(null))
            is AlbumItem.Model -> listOf(AlbumEffect.ShowModel(item, AlbumEffect.Where.PUCK))
        }
        return copy(isOut = false, inSpace = if (item is AlbumItem.Photo) null else inSpace) to effects
    }

    /** Back to the grid. A photo sent to space stays there; a model goes away. */
    fun back(): Pair<AlbumState, List<AlbumEffect>> {
        val item = focusedItem ?: return this to emptyList()
        val effects = if (item is AlbumItem.Model) listOf(AlbumEffect.HideModel) else emptyList()
        return copy(focused = null, isOut = false) to effects
    }
}

/** A finished touch, in 0..1 of the screen. */
sealed interface Gesture {
    data class Tap(val x: Float, val y: Float) : Gesture
    data object FlickUp : Gesture
    data object FlickDown : Gesture
    /** Any other slide (the grid scrolls with it as it goes). */
    data object Drag : Gesture
}

/** Follows one finger and tells, when it lifts, what kind of touch it was. Times in ms, places in 0..1. */
data class GestureTracker(
    private val start: Sample? = null,
    /** The latest moves, for the speed at the end. */
    private val samples: List<Sample> = emptyList(),
    /** The finger went further from where it landed than a tap may. */
    private val hasWandered: Boolean = false,
) {
    data class Sample(val t: Long, val x: Float, val y: Float)

    fun down(t: Long, x: Float, y: Float) = Sample(t, x, y).let { GestureTracker(it, listOf(it)) }

    fun move(t: Long, x: Float, y: Float) = copy(
        samples = (samples + Sample(t, x, y)).takeLast(MAX_SAMPLES),
        hasWandered = hasWandered || start.let { it != null && hypot(x - it.x, y - it.y) > TAP_SLOP },
    )

    fun up(t: Long, x: Float, y: Float): Gesture {
        val start = start ?: return Gesture.Drag
        val end = Sample(t, x, y)
        val isStill = !hasWandered && hypot(x - start.x, y - start.y) <= TAP_SLOP
        if (isStill && t - start.t <= TAP_MS) return Gesture.Tap(start.x, start.y) // where it landed
        // The speed over the last moments only: a slide that stopped before lifting is no flick
        val from = samples.lastOrNull { it.t <= t - FLICK_WINDOW_MS } ?: start
        val seconds = (t - from.t) / 1000f
        if (seconds <= 0f) return Gesture.Drag
        val vy = (end.y - from.y) / seconds
        val vx = (end.x - from.x) / seconds
        val dy = end.y - start.y
        val isVertical = abs(vy) > abs(vx)
        return when {
            isVertical && vy <= -FLICK_SPEED && dy <= -FLICK_DISTANCE -> Gesture.FlickUp
            isVertical && vy >= FLICK_SPEED && dy >= FLICK_DISTANCE -> Gesture.FlickDown
            else -> Gesture.Drag
        }
    }

    private companion object {
        const val TAP_SLOP = 0.02f
        const val TAP_MS = 300L
        const val FLICK_WINDOW_MS = 100L
        /** Screen heights per second. */
        const val FLICK_SPEED = 1.2f
        const val FLICK_DISTANCE = 0.08f
        const val MAX_SAMPLES = 32
    }
}

/** The grid of square tiles under a title, in pixels. */
data class AlbumGrid(val widthPx: Float, val columns: Int, val topPx: Float) {
    val cellPx: Float get() = widthPx / columns

    fun indexAt(x: Float, y: Float, scrollPx: Float, count: Int): Int? {
        if (y < topPx || x < 0f || x >= widthPx) return null
        val row = floor((y - topPx + scrollPx) / cellPx).toInt()
        val column = floor(x / cellPx).toInt().coerceIn(0, columns - 1)
        val index = row * columns + column
        return index.takeIf { row >= 0 && it < count }
    }

    fun clampScroll(scrollPx: Float, count: Int, viewHeightPx: Float): Float {
        val rows = ceil(count / columns.toFloat())
        val max = (topPx + rows * cellPx - viewHeightPx).coerceAtLeast(0f)
        return scrollPx.coerceIn(0f, max)
    }
}
