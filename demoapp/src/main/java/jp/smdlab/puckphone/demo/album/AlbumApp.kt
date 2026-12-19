package jp.smdlab.puckphone.demo.album

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.view.View
import jp.smdlab.puckphone.demo.PuckHost
import jp.smdlab.puckphone.demo.PuckPhoneApp
import jp.smdlab.puckphone.demo.PuckPhoneProtocol
import java.io.IOException
import java.util.concurrent.Executors

/**
 * C「飛び出すアルバム」: photos and 3D models on the puck. A model stands on the puck's screen;
 * flicked up, a photo flies out to the space screen and a model grows to its real size in space.
 */
class AlbumApp(context: Context) : PuckPhoneApp {

    private val appContext = context.applicationContext
    var state = AlbumState(items = emptyList())
        private set
    private var host: PuckHost? = null
    private var space: AlbumSpaceView? = null
    private var puck: AlbumView? = null

    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    private val images = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loading = mutableSetOf<String>()

    val hasPhotoPermission: Boolean
        get() = appContext.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

    override fun createScreen(context: Context): View {
        if (state.items.isEmpty()) state = AlbumState(items = loadItems())
        return AlbumView(context, this).also { puck = it }
    }

    override fun createSpaceScreen(context: Context): View = AlbumSpaceView(context, this).also { space = it }

    override fun onSpaceScreenGone() {
        space = null
    }

    override fun onHost(host: PuckHost?) {
        this.host = host
    }

    override fun close() {
        host?.hideModel()
        loader.shutdownNow()
    }

    /** Runs a gesture's result: the new state, then what it asks of the screens and the host. */
    fun update(result: Pair<AlbumState, List<AlbumEffect>>) {
        state = result.first
        result.second.forEach(::perform)
        puck?.invalidate()
    }

    private fun perform(effect: AlbumEffect) {
        when (effect) {
            is AlbumEffect.ShowModel -> showModel(effect.model, effect.where)
            AlbumEffect.HideModel -> host?.hideModel()
            is AlbumEffect.ShowInSpace -> space?.invalidate() // it draws state.inSpace; a new one draws it too
            AlbumEffect.PopOut -> host?.popOut()
        }
    }

    private fun showModel(model: AlbumItem.Model, where: AlbumEffect.Where) {
        val glb = try {
            appContext.assets.open(model.asset).use { it.readBytes() }
        } catch (e: IOException) {
            Log.w(TAG, "model ${model.asset} missing", e)
            return
        }
        val (place, size) = when (where) {
            AlbumEffect.Where.PUCK -> PuckPhoneProtocol.WHERE_PUCK to model.puckSizeM
            AlbumEffect.Where.SPACE -> PuckPhoneProtocol.WHERE_SPACE to model.spaceSizeM
        }
        host?.showModel(model.key, glb, place, size)
    }

    /**
     * The photo at about [sizePx], or null while it loads (then [onLoaded] runs on the main thread).
     */
    fun image(photo: AlbumItem.Photo, sizePx: Int, onLoaded: () -> Unit): Bitmap? {
        val key = "${photo.id}@$sizePx"
        images.get(key)?.let { return it }
        if (loader.isShutdown) return null
        if (loading.add(key)) {
            loader.execute {
                val bitmap = runCatching {
                    appContext.contentResolver.loadThumbnail(uriOf(photo), Size(sizePx, sizePx), null)
                }.onFailure { Log.w(TAG, "photo ${photo.id} failed", it) }.getOrNull()
                main.post {
                    loading.remove(key)
                    if (bitmap != null) images.put(key, bitmap)
                    onLoaded()
                }
            }
        }
        return null
    }

    /** The models that come with the app (the .glb files in assets/models), then the newest photos. */
    private fun loadItems(): List<AlbumItem> = loadModels() + loadPhotos()

    private fun loadModels(): List<AlbumItem.Model> =
        (appContext.assets.list(MODEL_DIR) ?: emptyArray())
            .filter { it.endsWith(".glb") }
            .sorted()
            .map { file ->
                val name = file.removeSuffix(".glb")
                AlbumItem.Model(
                    key = name,
                    title = MODEL_TITLES[name] ?: name,
                    asset = "$MODEL_DIR/$file",
                    puckSizeM = PUCK_MODEL_SIZE_M,
                    spaceSizeM = SPACE_MODEL_SIZE_M,
                )
            }

    private fun loadPhotos(): List<AlbumItem.Photo> {
        if (!hasPhotoPermission) return emptyList()
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME)
        val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        return runCatching {
            appContext.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, null, null, sort)
                ?.use { c ->
                    val id = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val name = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    buildList {
                        while (c.moveToNext() && size < MAX_PHOTOS) add(AlbumItem.Photo(c.getLong(id), c.getString(name) ?: ""))
                    }
                } ?: emptyList()
        }.onFailure { Log.w(TAG, "photo list failed", it) }.getOrDefault(emptyList())
    }

    private fun uriOf(photo: AlbumItem.Photo): Uri =
        ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photo.id)

    private companion object {
        const val TAG = "PuckPhoneDemo"
        const val MODEL_DIR = "models"
        const val MAX_PHOTOS = 60
        const val CACHE_BYTES = 32 * 1024 * 1024
        /** About the puck's width: it stands on the screen like a figure on a stand. */
        const val PUCK_MODEL_SIZE_M = 0.06f
        const val SPACE_MODEL_SIZE_M = 0.5f
        val MODEL_TITLES = mapOf("house" to "小さな家")
    }
}
