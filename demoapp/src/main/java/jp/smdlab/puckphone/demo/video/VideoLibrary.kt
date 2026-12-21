package jp.smdlab.puckphone.demo.video

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.util.Log

/** A video on the device. */
data class VideoItem(val uri: Uri, val title: String, val durationMs: Long)

/**
 * The device's videos, newest first: those in [DEMO_FOLDER] when there are any (so the screen recordings made while
 * filming the demo do not push them aside), else all (on AURA: the screen recordings in Movies). Needs the
 * READ_MEDIA_VIDEO permission, which the demo app's preview screen asks for: a service cannot.
 */
object VideoLibrary {
    private const val MAX_VIDEOS = 30
    /**
     * The videos put there for the demo: adb push to /sdcard/Movies/PuckPhone/, then have it scanned (am broadcast -a
     * android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/PuckPhone/<file>), or all videos show.
     */
    private const val DEMO_FOLDER = "Movies/PuckPhone/"

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED

    fun load(context: Context): List<VideoItem> {
        if (!hasPermission(context)) return emptyList()
        return query(context, inDemoFolder = true).ifEmpty { query(context, inDemoFolder = false) }
    }

    private fun query(context: Context, inDemoFolder: Boolean): List<VideoItem> {
        val where = if (inDemoFolder) "${MediaStore.Video.Media.RELATIVE_PATH} = ?" else null
        val args = if (inDemoFolder) arrayOf(DEMO_FOLDER) else null
        val columns = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
        )
        val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        return runCatching {
            context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, columns, where, args, sort)
                ?.use { c ->
                    val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    buildList {
                        while (c.moveToNext() && size < MAX_VIDEOS) {
                            val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(id))
                            add(VideoItem(uri, c.getString(name) ?: "?", c.getLong(duration)))
                        }
                    }
                } ?: emptyList()
        }.onFailure { Log.w("PuckPhoneDemo", "video list failed", it) }.getOrDefault(emptyList())
    }
}
