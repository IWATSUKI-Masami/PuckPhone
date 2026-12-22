package jp.smdlab.puckphone.host

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock

/**
 * The puck's turn from its gyro and accelerometer (Android's game rotation vector: z up, the heading from wherever it
 * started), kept for a second in [PoseHistory]. Whether it is the puck's, and how its axes lie, [GyroAxes] finds out.
 */
class PuckGyro(context: Context, private val log: (String) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    /** A turn already old is not given as now's: turning on from it would count that part twice. */
    private val history = PoseHistory(maxGapNanos = MAX_GAP_NANOS)
    /** Its own thread: a busy main thread would hold the samples back. */
    private var thread: HandlerThread? = null

    fun start() {
        val s = sensor ?: return log("ジャイロ：向きのセンサーが無い")
        stop()
        val t = HandlerThread("puck gyro").apply { start() }
        thread = t
        val ok = sensors.registerListener(this, s, PERIOD_US, Handler(t.looper))
        log("ジャイロ：${s.name}（${s.vendor}）${if (ok) "" else "を始められない"}")
    }

    fun stop() {
        sensors.unregisterListener(this)
        thread?.quitSafely()
        thread = null
        history.clear()
    }

    /** The sensor's axes in its fixed ones at [timeNanos] (elapsed realtime), if it was running then. */
    fun at(timeNanos: Long): Rigid? = history.at(timeNanos)

    fun now(): Rigid? = history.at(SystemClock.elapsedRealtimeNanos())

    /** As [now], or a little older when samples are held up: where a stale turn is better than none. */
    fun newest(): Rigid? = history.newest(SystemClock.elapsedRealtimeNanos(), MAX_AGE_NANOS)

    override fun onSensorChanged(event: SensorEvent) {
        val q = FloatArray(4)
        SensorManager.getQuaternionFromVector(q, event.values) // w first
        if (q.any { !it.isFinite() } || q.all { it == 0f }) return
        history.add(event.timestamp, Rigid.fromQuaternion(q[1].toDouble(), q[2].toDouble(), q[3].toDouble(), q[0].toDouble(), DoubleArray(3)))
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        /** 100 a second: no permission is needed up to 200. */
        const val PERIOD_US = 10_000
        const val MAX_GAP_NANOS = 30_000_000L
        const val MAX_AGE_NANOS = 200_000_000L
    }
}
