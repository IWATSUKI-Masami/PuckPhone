package jp.smdlab.puckphone.host

import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.max

/**
 * Makes a picture of the user's into a pattern film: choose it (or share it here), move it in the frame, see how well it
 * can be tracked, keep it, and print it. A plain window, no XR; [PatternTracker] looks for what is kept.
 */
class PatternActivity : ComponentActivity() {
    private val patterns by lazy { CustomPatterns(this) }
    private var picture: Bitmap? = null
    private var crop = PatternCrop()
    /** What the last look gave, for the crop as it is now; null while looking. */
    private var looked: Looked? = null
    private var lookJob: Job? = null
    private var isBusy = false

    private class Looked(val film: Bitmap, val quality: PatternQuality, val sameAs: String?)

    private lateinit var preview: ImageView
    private lateinit var verdict: TextView
    private lateinit var name: EditText
    private lateinit var keep: Button
    private lateinit var kept: LinearLayout
    private lateinit var sliders: List<SeekBar>

    private val pick = registerForActivityResult(PickVisualMedia()) { uri -> uri?.let(::open) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
        showKept()
        openShared(intent)
    }

    override fun onResume() {
        super.onResume()
        showKept() // the tracker may have tried them meanwhile
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShared(intent)
    }

    private fun openShared(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let(::open)
    }

    private fun open(uri: Uri) = work("画像を開けません") {
        val opened = withContext(Dispatchers.IO) { ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri), ::fitting) }
        picture = opened
        crop = PatternCrop()
        sliders.zip(listOf(0, SLIDER_STEPS / 2, SLIDER_STEPS / 2)).forEach { (slider, at) -> slider.progress = at }
        look()
    }

    /** No larger than the most zoom needs: a photo's own size may be too much for the memory. */
    private fun fitting(decoder: ImageDecoder, info: ImageDecoder.ImageInfo, @Suppress("UNUSED_PARAMETER") source: ImageDecoder.Source) {
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (w, h) = info.size.width to info.size.height
        val fill = max(PatternQuality.WIDTH_PX / w.toFloat(), PatternQuality.HEIGHT_PX / h.toFloat())
        val scale = minOf(1f, fill * DECODED_PER_FRAME, LONGEST_PX / max(w, h).toFloat())
        decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
    }

    /** Shows the crop as it is now, and once it rests, how well it can be tracked. */
    private fun look() {
        val from = picture ?: return
        val film = filmOf(from, crop)
        preview.setImageBitmap(film)
        looked = null
        keep.isEnabled = false
        verdict.text = "調べています…"
        lookJob?.cancel()
        lookJob = lifecycleScope.launch {
            delay(REST_MS)
            val result = withContext(Dispatchers.Default) {
                val grey = greyOf(film)
                Looked(film, PatternQuality.of(grey), sameAs(grey))
            }
            looked = result
            keep.isEnabled = !isBusy
            verdict.text = describe(result)
        }
    }

    /** The name of a pattern this one would be taken for: the system could not tell which is seen. */
    private fun sameAs(grey: Grey): String? {
        val own = FilmPattern.entries.asSequence().map { film -> film.label to { assets.open(film.file).use { BitmapFactory.decodeStream(it, null, FilmPattern.asIs()) } } }
        val customs = patterns.list().asSequence().map { entry -> entry.label to { CustomPatterns.read(entry) } }
        return (own + customs).firstOrNull { (_, read) ->
            // One that cannot be read, or was just deleted, is like none
            runCatching(read).getOrNull()?.let { PatternQuality.likenessOf(grey, greyOf(it)) > PatternQuality.SAME_LIKENESS } ?: false
        }?.first
    }

    private fun describe(result: Looked): String = buildString {
        append(result.quality.verdict.label)
        result.quality.faults.forEach { append("\n・").append(it.advice) }
        result.sameAs?.let { append("\n・登録済みの「$it」とそっくりなので、登録できません") }
        append("\n\n画像だけから見た目安です。印刷して確かめてください。")
    }

    private fun keepFilm() {
        val result = looked ?: return
        if (patterns.isFull) return tell("登録できるのは ${CustomPatterns.MOST} 枚までです。使わないものを消してください。")
        if (result.sameAs != null) return tell("「${result.sameAs}」とそっくりなので、登録できません。")
        val label = name.text.toString()
        work("登録できません") {
            val entry = withContext(Dispatchers.IO) {
                patterns.add(label, System.currentTimeMillis()) { CustomPatterns.writePng(result.film, it) }
            }
            name.text.clear()
            showKept()
            // Not looked at again: it would now be said to be like itself. Moving it does look again
            lookJob?.cancel()
            looked = null
            verdict.text = "「${entry.label}」として登録しました。"
            tell("「${entry.label}」を登録しました。「印刷用 PDF」で印刷して、パックに貼ってください。")
        }
    }

    /** Saves the sheet among the downloads and offers to send it to where it can be printed. */
    private fun makeSheet(entry: CustomPatterns.Entry) = work("PDF を作れません") {
        val file = "PuckPhone_Film_${entry.id}.pdf"
        val uri = withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file)
                put(MediaStore.Downloads.MIME_TYPE, PDF)
            }
            val made = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("no place for $file")
            try {
                (contentResolver.openOutputStream(made) ?: throw IOException("cannot write $made")).use {
                    PatternSheet.write(CustomPatterns.read(entry), entry.label, it)
                }
            } catch (e: Exception) {
                contentResolver.delete(made, null, null)
                throw e
            }
            made
        }
        tell("「ダウンロード」に $file を保存しました。実寸（100 %）で印刷してください。")
        val send = Intent(Intent.ACTION_SEND).setType(PDF).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, file))
    }

    private fun remove(entry: CustomPatterns.Entry) = work("消せません") {
        withContext(Dispatchers.IO) { patterns.remove(entry) }
        showKept()
        look()
        tell("「${entry.label}」を消しました。")
    }

    /** One thing at a time, saying why when it fails. */
    private fun work(failure: String, action: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true
        keep.isEnabled = false
        lifecycleScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, failure, e)
                tell("$failure：${e.message ?: e}")
            } finally {
                isBusy = false
                keep.isEnabled = looked != null
            }
        }
    }

    private fun tell(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    // --- the screen

    private fun buildScreen(): View {
        preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "フィルムになる部分"
        }
        verdict = TextView(this).apply { textSize = 17f; text = "画像を選ぶと、追いやすさを調べます。" }
        name = EditText(this).apply { hint = "絵柄の名前"; setSingleLine() }
        keep = button("登録") { keepFilm() }.apply { isEnabled = false }
        kept = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sliders = listOf(
            slider(0) { crop.copy(zoom = 1f + (MOST_ZOOM - 1f) * it) },
            slider(SLIDER_STEPS / 2) { crop.copy(x = it) },
            slider(SLIDER_STEPS / 2) { crop.copy(y = it) },
        )
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(PAD_PX, PAD_PX, PAD_PX, PAD_PX)
            addView(title("パックの絵柄を作る"))
            addView(button("画像を選ぶ") { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) })
            listOf("大きさ", "左右", "上下").zip(sliders).forEach { (label, slider) -> addView(TextView(context).apply { text = label }); addView(slider) }
            addView(verdict)
            addView(name)
            addView(keep)
            addView(title("登録した絵柄（${CustomPatterns.MOST} 枚まで）"))
            addView(kept)
            addView(button("PuckPhone に戻る") {
                startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            })
        }
        return LinearLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = true
            addView(preview, LinearLayout.LayoutParams(0, MATCH_PARENT, 2f).apply { setMargins(PAD_PX, PAD_PX, 0, PAD_PX) })
            addView(ScrollView(context).apply { addView(controls) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 3f))
        }
    }

    private fun showKept() {
        kept.removeAllViews()
        val entries = patterns.list()
        if (entries.isEmpty()) kept.addView(TextView(this).apply { text = "まだありません" })
        for (entry in entries) {
            kept.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply { text = if (entry.id in CustomPatterns.refused) "${entry.label}（グラスが受け付けず、追えません）" else entry.label; textSize = 17f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(button("印刷用 PDF") { makeSheet(entry) })
                addView(button("消す") { askToRemove(entry) })
            })
        }
    }

    private fun askToRemove(entry: CustomPatterns.Entry) {
        AlertDialog.Builder(this)
            .setMessage("「${entry.label}」を消しますか？印刷したフィルムは使えなくなります。")
            .setPositiveButton("消す") { _, _ -> remove(entry) }
            .setNegativeButton("やめる", null)
            .show()
    }

    private fun title(label: String) = TextView(this).apply { text = label; textSize = 21f; setPadding(0, PAD_PX, 0, PAD_PX / 2) }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun slider(start: Int, cropAt: (Float) -> PatternCrop) = SeekBar(this).apply {
        max = SLIDER_STEPS
        progress = start
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                crop = cropAt(progress / SLIDER_STEPS.toFloat())
                look()
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private companion object {
        const val TAG = "PuckPhone"
        const val PDF = "application/pdf"
        const val PAD_PX = 24
        const val SLIDER_STEPS = 200
        const val MOST_ZOOM = 4f
        /** A picture is read at up to this many times the frame's px, so that it stays sharp when enlarged. */
        const val DECODED_PER_FRAME = 2f
        const val LONGEST_PX = 6000f
        const val REST_MS = 200L

        fun filmOf(picture: Bitmap, crop: PatternCrop): Bitmap {
            val film = Bitmap.createBitmap(PatternQuality.WIDTH_PX, PatternQuality.HEIGHT_PX, Bitmap.Config.ARGB_8888)
            val (left, top, w, h) = crop.within(picture.width, picture.height)
            Canvas(film).run {
                drawColor(Color.WHITE) // under a picture with holes
                // From whole px: the frame's edges may be half a px off, which does not show
                val from = Rect(left.toInt(), top.toInt(), (left + w).toInt().coerceAtLeast(left.toInt() + 1), (top + h).toInt().coerceAtLeast(top.toInt() + 1))
                drawBitmap(picture, from, RectF(0f, 0f, film.width.toFloat(), film.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            return film
        }

        fun greyOf(image: Bitmap): Grey {
            val px = IntArray(image.width * image.height)
            image.getPixels(px, 0, image.width, 0, 0, image.width, image.height)
            return Grey(image.width, image.height, FloatArray(px.size) {
                0.299f * Color.red(px[it]) + 0.587f * Color.green(px[it]) + 0.114f * Color.blue(px[it])
            })
        }
    }
}
