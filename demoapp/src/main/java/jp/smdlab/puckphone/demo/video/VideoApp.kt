package jp.smdlab.puckphone.demo.video

import android.content.Context
import android.view.View
import jp.smdlab.puckphone.demo.PuckPhoneApp

/**
 * F「動画プレーヤーのリモコン」: the video large in space, its remote on the puck. Floating
 * controls are hard to hit in XR; on the puck the thumb finds them, and fine seeking is a slide.
 */
class VideoApp(context: Context) : PuckPhoneApp {

    private val appContext = context.applicationContext
    val playback = VideoPlayback(appContext)
    var videos: List<VideoItem> = emptyList()
        private set
    var index = 0
        private set
    private val listeners = mutableSetOf<() -> Unit>()
    private var lastLoadNanos = 0L

    init {
        playback.onChange = { listeners.toList().forEach { it() } }
    }

    /** Called when the player changes (new video, size, end, error); for the screens to redraw. */
    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    /** Why there is nothing to play, or null. Looks again now and then: the permission may come later. */
    val emptyReason: String?
        get() = when {
            videos.isEmpty() && retryDue() -> { refresh(); emptyReason }
            !VideoLibrary.hasPermission(appContext) ->
                "動画を読む許可がありません。\nランチャーの「PuckPhone Demo」を開いて許可してください"
            videos.isEmpty() -> "端末に動画がありません。\n画面録画などで動画を作ってください"
            else -> null
        }

    override fun createScreen(context: Context): View {
        refresh()
        return VideoRemoteView(context, this)
    }

    override fun createSpaceScreen(context: Context): View {
        refresh()
        return VideoSpaceView(context, this)
    }

    override fun close() = playback.release()

    /** Shows the previous (-1) or next (+1) video, playing it if one was playing. */
    fun select(delta: Int) {
        if (videos.isEmpty()) return
        index = (index + delta).mod(videos.size)
        playback.load(videos[index], play = playback.wantsToPlay)
    }

    /** Reads the video list once (or again, if it was empty: the permission may have come since). */
    private fun refresh() {
        if (videos.isNotEmpty()) return
        lastLoadNanos = System.nanoTime()
        videos = VideoLibrary.load(appContext)
        index = 0
        videos.firstOrNull()?.let { playback.load(it, play = false) }
    }

    private fun retryDue() = System.nanoTime() - lastLoadNanos > RETRY_NANOS

    private companion object {
        const val RETRY_NANOS = 2_000_000_000L
    }
}
