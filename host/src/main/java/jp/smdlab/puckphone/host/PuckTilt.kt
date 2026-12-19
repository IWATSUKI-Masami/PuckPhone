package jp.smdlab.puckphone.host

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * The puck's tilt from its own gravity sensor, if it has one, sent to the PuckPhone app.
 * Stand-in until the marker tracking gives the puck's pose from the glasses' camera.
 *
 * To check on the device: whether the puck has the sensor, and whether its axes match the
 * trackpad held in portrait (x right, y up, z out of the pad, as on a phone).
 */
class PuckTilt(
    context: Context,
    private val onGravity: (x: Float, y: Float, z: Float) -> Unit,
    private val log: (String) -> Unit,
) : SensorEventListener {

    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? =
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var lastLogNanos = 0L

    fun start() {
        val s = sensor ?: return log("tilt: the puck has no gravity or accelerometer sensor")
        val ok = sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
        log("tilt: ${s.name} (${s.stringType}) registered=$ok")
    }

    fun stop() = sensors.unregisterListener(this)

    override fun onSensorChanged(event: SensorEvent) {
        val (sx, sy, sz) = event.values
        // Sensor frame (y up, reads the holding push) → screen frame (y down, the gravity itself)
        onGravity(-sx, sy, -sz)
        if (event.timestamp - lastLogNanos > LOG_EVERY_NANOS) {
            lastLogNanos = event.timestamp
            log("tilt: sensor %.1f %.1f %.1f".format(sx, sy, sz))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val LOG_EVERY_NANOS = 2_000_000_000L
    }
}
