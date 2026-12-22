package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.xr.arcore.AugmentedImage
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.AugmentedImageDatabase
import androidx.xr.runtime.AugmentedImageDatabaseEntryMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Finds the puck by its pattern film ([FilmPattern]) with the system's own image tracking: no camera and no
 * calibration in the app. On the main thread.
 */
class PatternTracker(private val context: Context, private val log: (String) -> Unit) {
    /** Made once: the images do not change while the app runs. */
    private var images: AugmentedImageDatabase? = null
    private var session: Session? = null
    /** Subscribed to once for a session: a subscription lives as long as the session. */
    private var found: StateFlow<Collection<AugmentedImage>>? = null
    private var followed: Int? = null

    private var lastLogMs = 0L
    private var frames = 0
    private var seenFrames = 0
    private var newPoses = 0
    private var lastSeen: Rigid? = null
    private var lastCover: Rigid? = null

    /**
     * Gives [onFace] the puck's face in the world (perception space) every frame it is tracked, by which film
     * (its index), and whether the system has a new pose or repeats its last; and a folio cover's inside in the world,
     * when it has a new pose too. Until cancelled; returns, having said why, when it cannot start.
     */
    suspend fun follow(s: Session, onFace: (Rigid, Int, Boolean, cover: Rigid?) -> Unit) {
        val database = images ?: load()?.also { images = it } ?: return
        if (!configure(s, database)) return
        val tracked = found?.takeIf { session === s } ?: AugmentedImage.subscribe(s).also { found = it; session = s }
        followed = null
        resetCounts()
        log("追跡：パックの絵柄を探す（OS の画像追跡：${FilmPattern.entries.joinToString { it.label }}）")
        while (true) {
            awaitFrame()
            val all = tracked.value.map { it.state.value }
            val states = all.filter { it.trackingState == TrackingState.TRACKING }
            val film = puckFilm(states.map { it.index }, followed)?.let { index -> states.first { it.index == index } }
            val image = film?.centerPose?.toRigid()
            val isNew = image != null && (film.index != followed || !image.isSameAs(lastSeen))
            // Only a new one: a pose left from before, once the cover is out of sight, says nothing of it now. Compared
            // also while the puck is out of sight, or the old pose would seem new when the puck is back
            val terrazzo = states.firstOrNull { it.index == FilmPattern.TERRAZZO.ordinal }?.centerPose?.toRigid()
            val newCover = terrazzo?.takeIf { coverFilm(film?.index) != null && !it.isSameAs(lastCover) }
            if (terrazzo != null) lastCover = terrazzo
            if (image != null) {
                followed = film.index
                onFace(FilmPattern.faceToWorld(image), film.index, isNew, newCover?.let(FilmPattern::faceToWorld))
            }
            lastSeen = image
            count(image != null, isNew, all)
        }
    }

    /** Turns the system's image tracking off (it costs power). */
    fun stop(s: Session) {
        if (s.config.augmentedImageDatabase == null) return
        runCatching { s.configure(s.config.copy(augmentedImageDatabase = null)) }.onFailure { log("追跡：画像追跡を止められない: $it") }
    }

    private suspend fun load(): AugmentedImageDatabase? = try {
        withContext(Dispatchers.IO) {
            AugmentedImageDatabase().apply {
                for (film in FilmPattern.entries) {
                    // DYNAMIC: the film moves with the puck
                    val index = addAugmentedImageDatabaseEntry(AugmentedImageDatabaseEntryMode.DYNAMIC, bitmapOf(film), FilmPattern.IMAGE_WIDTH_M)
                    check(index == film.ordinal) { "${film.file} got index $index" }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("追跡できない：絵柄を登録できない: $e")
        null
    }

    /** As the system takes it: ARGB_8888, at its own size. */
    private fun bitmapOf(film: FilmPattern): Bitmap {
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.assets.open(film.file).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("${film.file} is not an image")
    }

    private fun configure(s: Session, database: AugmentedImageDatabase): Boolean {
        val configured = runCatching { s.configure(s.config.copy(augmentedImageDatabase = database)) }
            .getOrElse { e -> log("追跡できない：画像追跡を設定できない: $e"); return false }
        if (configured is SessionConfigureSuccess) return true
        log("追跡できない：画像追跡を設定できない（権限 $PERMISSION は？）: $configured")
        return false
    }

    private fun Rigid.isSameAs(other: Rigid?) =
        other != null && translation.contentEquals(other.translation) && rotation.contentEquals(other.rotation)

    private fun resetCounts() {
        frames = 0
        seenFrames = 0
        newPoses = 0
        lastLogMs = SystemClock.uptimeMillis()
    }

    /** Every [PuckFollower.LOG_EVERY_MS]: how the tracking does. */
    private fun count(isSeen: Boolean, isNew: Boolean, all: List<AugmentedImage.State>) {
        frames++
        if (isSeen) seenFrames++
        if (isNew) newPoses++
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastLogMs
        if (elapsed < PuckFollower.LOG_EVERY_MS) return
        val film = followed?.let { FilmPattern.entries.getOrNull(it)?.label }
        log("追跡：%d/%d フレームで見つけた（%s、更新 %.0f 回/秒、OS から %s）".format(seenFrames, frames, film ?: "絵柄はまだ見えない",
            newPoses * MS_PER_S / elapsed, if (all.isEmpty()) "0 枚" else all.joinToString { "${it.index}:${it.trackingState}" }))
        resetCounts()
    }

    companion object {
        const val PERMISSION = "android.permission.SCENE_UNDERSTANDING_COARSE"
        private const val MS_PER_S = 1000.0

        /**
         * Which of the films in view is the puck's. The starry one, when there: the other may be a folio cover's. Once
         * it was followed no other takes its place, or the screen would jump to the cover while the puck is hidden.
         */
        fun puckFilm(inView: List<Int>, followed: Int?): Int? {
            val starry = FilmPattern.STARRY.ordinal
            return if (starry in inView || followed == starry) starry.takeIf { it in inView } else inView.firstOrNull()
        }

        /** The film on a folio cover's inside, while [puck] is the puck's: the terrazzo one beside the starry one. */
        fun coverFilm(puck: Int?): Int? = FilmPattern.TERRAZZO.ordinal.takeIf { puck == FilmPattern.STARRY.ordinal }
    }
}
