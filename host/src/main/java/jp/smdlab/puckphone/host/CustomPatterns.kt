package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** The user's own pattern films, kept in the app: each an image as [FilmPattern]'s, named by when it was made. */
class CustomPatterns(private val folder: File) {
    constructor(context: Context) : this(File(context.filesDir, "patterns"))

    data class Entry(val id: String, val label: String, val image: File)

    /** Oldest first. */
    fun list(): List<Entry> = folder.listFiles { f -> f.extension == "png" }.orEmpty().sortedBy { it.name }.map { image ->
        val name = File(folder, "${image.nameWithoutExtension}.txt")
        Entry(image.nameWithoutExtension, if (name.isFile) name.readText() else image.nameWithoutExtension, image)
    }

    val isFull: Boolean
        get() = list().size >= MOST

    /** Keeps a pattern whose image [write] writes; it is listed only once it is whole. */
    fun add(label: String, nowMs: Long, write: (File) -> Unit): Entry {
        check(!isFull) { "there are $MOST patterns already" }
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot make $folder")
        val id = generateSequence(nowMs) { it + 1 }.map(Long::toString).first { !File(folder, "$it.png").exists() }
        val part = File(folder, "$id.part")
        val name = File(folder, "$id.txt")
        val image = File(folder, "$id.png")
        try {
            write(part)
            name.writeText(cleaned(label).ifEmpty { "自分の絵柄 $id" })
            if (!part.renameTo(image)) throw IOException("cannot name $image")
        } catch (e: IOException) {
            part.delete()
            name.delete()
            throw e
        }
        changes.incrementAndGet()
        return Entry(id, name.readText(), image)
    }

    fun remove(entry: Entry) {
        if (!entry.image.delete() && entry.image.exists()) throw IOException("cannot delete ${entry.image}")
        File(folder, "${entry.id}.txt").delete()
        changes.incrementAndGet()
    }

    companion object {
        /** How many are looked for beside the app's own two; the system's own limit is not known. */
        const val MOST = 4
        private const val LABEL_LENGTH = 24

        /** Goes up with every change, so that a tracker already running looks again. */
        val changes = AtomicInteger()

        /** The ids of those the system did not take when last tried, for the user to see. */
        @Volatile
        var refused: Set<String> = emptySet()

        /** One short line. */
        fun cleaned(label: String): String = label.filterNot(Char::isISOControl).trim().take(LABEL_LENGTH)

        fun writePng(bitmap: Bitmap, file: File) = file.outputStream().use {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("cannot write $file")
        }

        fun read(entry: Entry): Bitmap = entry.image.inputStream().use { BitmapFactory.decodeStream(it, null, FilmPattern.asIs()) }
            ?: throw IOException("${entry.image} is not an image")
    }
}
