package jp.smdlab.puckphone.demo

import android.app.Activity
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

/**
 * The PuckPhone screens on an ordinary phone, without AURA: the phone's touchscreen stands in for
 * the trackpad, and its own gravity sensor for the puck's tilt. An app's space screen, if it has
 * one, is shown small above the puck screen.
 */
class PreviewActivity : Activity(), SensorEventListener {

    private lateinit var container: FrameLayout
    private val screens = mutableListOf<View>()
    private val sensors by lazy { getSystemService(SensorManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("パック迷路") { show(MazeApp()) })
            addView(button("メモ") { show(MemoApp()) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        show(MazeApp())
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
