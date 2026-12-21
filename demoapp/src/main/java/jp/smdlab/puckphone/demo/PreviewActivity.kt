package jp.smdlab.puckphone.demo

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import jp.smdlab.puckphone.demo.album.AlbumApp
import jp.smdlab.puckphone.demo.folio.FolioApp
import jp.smdlab.puckphone.demo.video.VideoApp

/**
 * The PuckPhone screens on an ordinary phone, without AURA: the phone's touchscreen stands in for
 * the trackpad, and its own gravity sensor for the puck's tilt. An app's space screen, if it has
 * one, is shown small above the puck screen.
 */
class PreviewActivity : Activity(), SensorEventListener {

    private lateinit var container: FrameLayout
    private val screens = mutableListOf<View>()
    private var current: PuckPhoneApp? = null
    private val sensors by lazy { getSystemService(SensorManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("パック迷路") { show(MazeApp()) })
            addView(button("メモ") { show(MemoApp()) })
            addView(button("動画") { show(VideoApp(this@PreviewActivity)) })
            addView(button("アルバム") { show(AlbumApp(this@PreviewActivity)) })
            addView(button("手帳型") { show(FolioApp()) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        show(MazeApp())
        // F and C read the device's videos and photos; the services cannot ask, so the preview asks once for all
        val missing = listOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onDestroy() {
        current?.close()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gravity?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onPause() {
        sensors.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val g = PhoneGravity.toScreenFrame(event.values)
        screens.forEach { (it as? GravityListener)?.onGravity(g) }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun show(app: PuckPhoneApp) {
        current?.onHost(null)
        current?.run {
            onSpaceScreenGone()
            onCoverScreenGone()
            close()
        }
        current = app
        app.onHost(previewHost)
        container.removeAllViews()
        screens.clear()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        app.createSpaceScreen(this)?.let { space ->
            column.addView(space, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, SPACE_WEIGHT))
            screens += space
        }
        val puck = app.createScreen(this)
        val cover = app.createCoverScreen(this)
        if (cover == null) {
            column.addView(puck, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            // The folio case opened like a book: the cover on the left, the puck on the right
            val pages = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pages.addView(cover, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            pages.addView(puck, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            column.addView(pages, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            column.addView(foldSlider(app), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            screens += cover
        }
        screens += puck
        container.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** No space here: what the app asks of the host is shown as a short note. */
    private val previewHost = object : PuckHost {
        override val drawsPuckModels = false
        override fun popOut() = note("空間へ飛び出す")
        override fun showModel(key: String, glb: ByteArray, where: Int, sizeM: Float) =
            note("3D「$key」を${if (where == PuckPhoneProtocol.WHERE_PUCK) "パックの上" else "空間"}に（%.2f m）".format(sizeM))
        override fun hideModel() = note("3D を消す")
        // The maze puts its walls and ball once a maze: noted then, while the ball's moves are not
        override fun putModel(key: String, glb: ByteArray, x: Float, y: Float, z: Float) = note("3D「$key」をパックの上に（${glb.size} バイト）")
        override fun moveModel(key: String, x: Float, y: Float, z: Float) = Unit
        private fun note(text: String) = Toast.makeText(this@PreviewActivity, text, Toast.LENGTH_SHORT).show()
    }

    /** No hinge here: a slider stands for the cover's opening angle, 0 (closed) to 180 (flat). */
    private fun foldSlider(app: PuckPhoneApp): View {
        val label = TextView(this).apply { text = "開き角度 180°" }
        val slider = SeekBar(this).apply {
            max = FLAT_DEG
            progress = FLAT_DEG
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    label.text = "開き角度 $value°"
                    app.onFold(value.toFloat())
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        app.onFold(FLAT_DEG.toFloat())
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(slider)
        }
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    private companion object {
        /** The space screen's share of the height, against 1 for the puck screen. */
        const val SPACE_WEIGHT = 0.35f
        const val FLAT_DEG = 180
    }
}
