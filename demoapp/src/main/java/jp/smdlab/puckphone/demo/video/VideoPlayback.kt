package jp.smdlab.puckphone.demo.video

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import java.io.IOException

/**
 * The one player both screens share: the space screen gives it a surface to draw on, the remote on
 * the puck drives it. Main thread only.
 */
class VideoPlayback(private val context: Context) {

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var isPrepared = false
    private var playWhenReady = false
    /** Paused because the space screen went away: plays again when a surface comes back. */
    private var resumeOnSurface = false

    var current: VideoItem? = null
        private set
    /** Why nothing plays, for the screens to show; null when fine. */
    var error: String? = null
        private set
    var volume = 1f
        private set
    var videoWidth = 0
        private set
    var videoHeight = 0
        private set

    /** Called on prepared, video size, completion and error, for the screens to redraw. */
    var onChange: () -> Unit = {}

    /** Whether the user wants it playing (also while the next video is still loading). */
    val wantsToPlay: Boolean get() = playWhenReady
    val isPlaying: Boolean get() = ask(false) { it.isPlaying }
    val positionMs: Long get() = ask(0L) { it.currentPosition.toLong() }
    val durationMs: Long
        get() = ask(0L) { it.duration.toLong() }.takeIf { it > 0 } ?: current?.durationMs ?: 0

    /**
     * Calls the player only when it is ready. The player can turn to its error state before the
     * error reaches us; then its calls throw, and the answer is [default] until the error arrives.
     */
    private inline fun <T> ask(default: T, call: (MediaPlayer) -> T): T {
        val p = player ?: return default
        if (!isPrepared) return default
        return try {
            call(p)
        } catch (e: IllegalStateException) {
            default
        }
    }

    fun load(item: VideoItem, play: Boolean) {
        release()
        current = item
        error = null
        playWhenReady = play
        val p = MediaPlayer()
        player = p
        p.setOnPreparedListener {
            isPrepared = true
            it.setVolume(volume, volume)
            if (playWhenReady) it.start()
            onChange()
        }
        p.setOnVideoSizeChangedListener { _, w, h ->
            videoWidth = w
            videoHeight = h
            onChange()
        }
        p.setOnCompletionListener { onChange() }
        p.setOnErrorListener { _, what, extra ->
            error = "再生できません（$what / $extra）"
            isPrepared = false
            onChange()
            true
        }
        try {
            p.setDataSource(context, item.uri)
            p.setSurface(surface)
            p.prepareAsync()
        } catch (e: IOException) {
            fail(e)
        } catch (e: SecurityException) {
            fail(e)
        } catch (e: IllegalStateException) {
            fail(e)
        } catch (e: IllegalArgumentException) {
            fail(e)
        }
    }

    fun play() {
        playWhenReady = true
        ask(Unit) { it.start() }
    }

    fun pause() {
        playWhenReady = false
        resumeOnSurface = false
        ask(Unit) { it.pause() }
    }

    /** Pauses when playing or about to play (a video still loading), else plays. */
    fun toggle() = if (isPlaying || (playWhenReady && !isPrepared)) pause() else play()

    /** @param exact false while dragging (quick, to a key frame); true when the thumb lifts */
    fun seekTo(ms: Long, exact: Boolean) {
        val mode = if (exact) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_PREVIOUS_SYNC
        val to = ms.coerceIn(0, durationMs)
        ask(Unit) { it.seekTo(to, mode) }
    }

    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        ask(Unit) { it.setVolume(volume, volume) }
    }

    /** The space screen's surface: the video draws there, and plays on if it was playing. */
    fun setSurface(s: Surface) {
        surface = s
        player?.setSurface(s)
        if (resumeOnSurface) play()
        resumeOnSurface = false
    }

    /** The space screen's surface [s] went away: pause until a surface comes back. Another
     * screen's newer surface is kept. */
    fun clearSurface(s: Surface) {
        if (surface !== s) return
        surface = null
        player?.setSurface(null)
        val wasPlaying = playWhenReady
        pause()
        resumeOnSurface = wasPlaying
    }

    fun release() {
        player?.release()
        player = null
        isPrepared = false
        videoWidth = 0
        videoHeight = 0
    }

    private fun fail(e: Exception) {
        Log.w("PuckPhoneDemo", "video load failed", e)
        error = "開けません：${e.javaClass.simpleName}"
        release()
        onChange()
    }
}
