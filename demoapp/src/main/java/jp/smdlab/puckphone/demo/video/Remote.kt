package jp.smdlab.puckphone.demo.video

/** Times as a player shows them: 1:05, or 1:02:03 past an hour. */
object TimeText {
    fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        val h = total / 3600
        val m = (total / 60) % 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

/** The video split evenly into chapters, to jump with one tap. */
object Chapters {
    fun starts(durationMs: Long, count: Int): List<Long> =
        if (durationMs <= 0 || count <= 0) emptyList() else List(count) { durationMs * it / count }

    /** The chapter playing at [positionMs], or -1 without chapters. */
    fun indexAt(starts: List<Long>, positionMs: Long): Int = starts.indexOfLast { it <= positionMs }
}

/**
 * Fine seeking: the thumb slides on the pad and the video moves a fixed time per pad width, from
 * where it was when the thumb landed, so a few seconds are easy to hit (the seek bar is too coarse
 * for that on a long video).
 *
 * @param startX where the thumb landed, in 0..1 of the pad width
 */
data class Scrub(val startX: Float, val startPositionMs: Long) {
    fun positionAt(x: Float, durationMs: Long): Long {
        val moved = ((x - startX) * MS_PER_WIDTH).toLong()
        return (startPositionMs + moved).coerceIn(0, durationMs.coerceAtLeast(0))
    }

    companion object {
        /** One pad width is this much video. */
        const val MS_PER_WIDTH = 30_000L
    }
}

/** What a touch on the remote landed on. */
sealed interface RemoteHit {
    data object PlayPause : RemoteHit
    data class Skip(val deltaMs: Long) : RemoteHit
    /** The previous (-1) or next (+1) video. */
    data class Video(val delta: Int) : RemoteHit
    data object SeekBar : RemoteHit
    data object ScrubPad : RemoteHit
    data object Volume : RemoteHit
    data class Chapter(val index: Int) : RemoteHit
}

/**
 * The remote's layout in 0..1 of the puck screen (x right, y down). Rows from the top: title and
 * time, seek bar, buttons, fine-seek pad, volume, chapters. Big targets, as the thumb is on a
 * trackpad, not on the picture.
 */
object RemoteLayout {
    val HEADER_ROW = 0.00f..0.13f
    val BAR_ROW = 0.14f..0.24f
    val BUTTON_ROW = 0.27f..0.43f
    val PAD_ROW = 0.47f..0.70f
    val VOLUME_ROW = 0.73f..0.81f
    val CHAPTER_ROW = 0.85f..0.98f

    const val BAR_LEFT = 0.06f
    const val BAR_RIGHT = 0.94f
    const val SKIP_MS = 10_000L
    const val CHAPTERS = 5

    /** The buttons, left to right, each a fifth of the width. */
    val BUTTONS: List<RemoteHit> = listOf(
        RemoteHit.Video(-1), RemoteHit.Skip(-SKIP_MS), RemoteHit.PlayPause, RemoteHit.Skip(SKIP_MS), RemoteHit.Video(1),
    )

    fun hitAt(x: Float, y: Float): RemoteHit? {
        if (x < 0f || x > 1f) return null
        val column = { n: Int -> (x * n).toInt().coerceIn(0, n - 1) }
        return when (y) {
            in BAR_ROW -> RemoteHit.SeekBar
            in BUTTON_ROW -> BUTTONS[column(BUTTONS.size)]
            in PAD_ROW -> RemoteHit.ScrubPad
            in VOLUME_ROW -> RemoteHit.Volume
            in CHAPTER_ROW -> RemoteHit.Chapter(column(CHAPTERS))
            else -> null
        }
    }

    /** Where on the seek bar (or the volume bar) x is, 0..1. */
    fun barFraction(x: Float): Float = ((x - BAR_LEFT) / (BAR_RIGHT - BAR_LEFT)).coerceIn(0f, 1f)
}
