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
 * Finds the puck by its pattern film ([FilmPattern], or one of the user's own, [CustomPatterns]) with the system's own image tracking: no camera and no
 * calibration in the app. On the main thread.
 */
class PatternTracker(private val context: Context, private val log: (String) -> Unit) {
    /** The images looked for: [labels] by their index, and which of the user's own ([customs]) they were made with. */
    private class Images(val database: AugmentedImageDatabase, val labels: List<String>, val customs: List<String>)

    private val custom = CustomPatterns(context)
    /** Made again only when the user's own patterns have changed. */
    private var images: Images? = null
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
        var changes = CustomPatterns.changes.get()
        if (!lookFor(s)) return
        val tracked = found?.takeIf { session === s } ?: AugmentedImage.subscribe(s).also { found = it; session = s }
        startOver()
        while (true) {
            awaitFrame()
            // The user's own were changed in the other window while this one kept running
            val changesNow = CustomPatterns.changes.get()
            if (changesNow != changes) {
                changes = changesNow
                if (!lookFor(s)) return
                startOver()
                continue
            }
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

    private fun startOver() {
        followed = null
        lastSeen = null
        lastCover = null
        resetCounts()
        log("追跡：パックの絵柄を探す（OS の画像追跡：${images?.labels?.joinToString()}）")
    }

    /** Has the system look for the patterns there are now; false, having said why, when it cannot. */
    private suspend fun lookFor(s: Session): Boolean {
        val loaded = load() ?: return false
        if (configure(s, loaded.database)) {
            images = loaded
            return true
        }
        // Perhaps one of the user's own images is refused: the app's two must work all the same
        if (loaded.customs.isEmpty()) return false
        log("追跡：登録した絵柄なしでやり直す")
        val own = make(emptyList()) ?: return false
        if (!configure(s, own.database)) return false
        CustomPatterns.refused = loaded.customs.toSet()
        images = Images(own.database, own.labels, loaded.customs) // not tried again until they change
        return true
    }

    /** Turns the system's image tracking off (it costs power). */
    fun stop(s: Session) {
        if (s.config.augmentedImageDatabase == null) return
        runCatching { s.configure(s.config.copy(augmentedImageDatabase = null)) }.onFailure { log("追跡：画像追跡を止められない: $it") }
    }

    private suspend fun load(): Images? {
        val entries = withContext(Dispatchers.IO) { custom.list() }
        return images?.takeIf { it.customs == entries.map(CustomPatterns.Entry::id) } ?: make(entries)
    }

    private suspend fun make(customs: List<CustomPatterns.Entry>): Images? = try {
        withContext(Dispatchers.IO) {
            val database = AugmentedImageDatabase()
            val labels = mutableListOf<String>()
            for (film in FilmPattern.entries) {
                val index = database.add(bitmapOf(film))
                check(index == film.ordinal) { "${film.file} got index $index" }
                labels += film.label
            }
            val refused = mutableSetOf<String>()
            for (entry in customs) {
                val index = try {
                    database.add(CustomPatterns.read(entry))
                } catch (e: Exception) {
                    log("追跡：「${entry.label}」は登録できない: $e")
                    refused += entry.id
                    continue
                }
                check(index == labels.size) { "${entry.label} got index $index" }
                labels += entry.label
            }
            CustomPatterns.refused = refused
            Images(database, labels, customs.map(CustomPatterns.Entry::id))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("追跡できない：絵柄を登録できない: $e")
        null
    }

    /** DYNAMIC: the film moves with the puck. */
    private fun AugmentedImageDatabase.add(image: Bitmap): Int =
        addAugmentedImageDatabaseEntry(AugmentedImageDatabaseEntryMode.DYNAMIC, image, FilmPattern.IMAGE_WIDTH_M)

    private fun bitmapOf(film: FilmPattern): Bitmap =
        context.assets.open(film.file).use { BitmapFactory.decodeStream(it, null, FilmPattern.asIs()) }
            ?: throw IOException("${film.file} is not an image")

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
        val film = followed?.let { images?.labels?.getOrNull(it) }
        log("追跡：%d/%d フレームで見つけた（%s、更新 %.0f 回/秒、OS から %s）".format(seenFrames, frames, film ?: "絵柄はまだ見えない",
            newPoses * MS_PER_S / elapsed, if (all.isEmpty()) "0 枚" else all.joinToString { "${it.index}:${it.trackingState}" }))
        resetCounts()
    }

    companion object {
        const val PERMISSION = "android.permission.SCENE_UNDERSTANDING_COARSE"
        private const val MS_PER_S = 1000.0

        /**
         * Which of the films in view is the puck's. Any but the terrazzo one, when there: that may be a folio cover's.
         * Once such a one was followed no other takes its place, or the screen would jump to the cover, or to another
         * thing with a pattern, while the puck is hidden.
         */
        fun puckFilm(inView: List<Int>, followed: Int?): Int? {
            val terrazzo = FilmPattern.TERRAZZO.ordinal
            if (followed != null && followed != terrazzo) return followed.takeIf { it in inView }
            return inView.filter { it != terrazzo }.minOrNull() ?: inView.firstOrNull()
        }

        /** The film on a folio cover's inside, while [puck] is the puck's: the terrazzo one beside any other. */
        fun coverFilm(puck: Int?): Int? = FilmPattern.TERRAZZO.ordinal.takeIf { puck != null && puck != it }
    }
}
