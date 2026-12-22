package jp.smdlab.puckphone.host

import android.util.Log
import java.util.Locale

/**
 * The pattern film's pose of every frame, with the puck's gyro turn, to the log for tools/pose_lag.py. Off unless
 * `adb shell setprop log.tag.PuckPose DEBUG` was given before the app started.
 */
class PoseRecord {
    val isOn = Log.isLoggable(TAG, Log.DEBUG)

    /** One line: ms, 1 for a new pose, x y z (m), quaternion x y z w, and the gyro's quaternion when it runs. */
    fun add(uptimeMs: Long, isNew: Boolean, faceToWorld: Rigid, gyro: Rigid?) {
        val numbers = faceToWorld.translation.toList() + faceToWorld.quaternion().toList() + (gyro?.quaternion()?.toList() ?: emptyList())
        Log.d(TAG, "$uptimeMs ${if (isNew) 1 else 0} " + numbers.joinToString(" ") { "%.5f".format(Locale.ROOT, it) })
    }

    private companion object {
        const val TAG = "PuckPose"
    }
}
