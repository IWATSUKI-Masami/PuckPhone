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
import android.widget.Toast
import jp.smdlab.puckphone.demo.album.AlbumApp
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
        current?.close()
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
        column.addView(puck, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        screens += puck
        container.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** No space here: what the app asks of the host is shown as a short note. */
    private val previewHost = object : PuckHost {
        override fun popOut() = note("空間へ飛び出す")
        override fun showModel(key: String, glb: ByteArray, where: Int, sizeM: Float) =
            note("3D「$key」を${if (where == PuckPhoneProtocol.WHERE_PUCK) "パックの上" else "空間"}に（%.2f m）".format(sizeM))
        override fun hideModel() = note("3D を消す")
        private fun note(text: String) = Toast.makeText(this@PreviewActivity, text, Toast.LENGTH_SHORT).show()
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    private companion object {
        /** The space screen's share of the height, against 1 for the puck screen. */
        const val SPACE_WEIGHT = 0.35f
    }
}
