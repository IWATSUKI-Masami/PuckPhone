package jp.smdlab.puckphone.host

import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.Hand
import androidx.xr.arcore.HandJointType
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Both hands' index fingertips from the glasses' hand tracking, in the world (perception space), while tracked:
 * read by the puck screen's cursor and by aligning by finger. On the main thread; the tips are updated from the
 * hand tracking's flows.
 */
class Fingertips(
    private val activity: ComponentActivity,
    private val log: (String) -> Unit,
) {
    private val jobs = ArrayList<Job>()
    /** Each hand's (index fingertip, palm), read together so a frame never pairs one hand's old and new joints. */
    private val hands = listOf(AtomicReference<Pair<DoubleArray, DoubleArray?>?>(null), AtomicReference<Pair<DoubleArray, DoubleArray?>?>(null))
    private var session: Session? = null

    val isRunning: Boolean
        get() = jobs.isNotEmpty()

    /** The tips seen now, in the world. */
    fun inWorld(): List<DoubleArray> = hands.mapNotNull { it.get()?.first }

    /** Each hand seen now, in the world: its index fingertip and its palm's centre (null when not seen). */
    fun handsInWorld(): List<Pair<DoubleArray, DoubleArray?>> = hands.mapNotNull { it.get() }

    /** Turns the hand tracking on and follows both tips; false (and says why) when it cannot. */
    fun start(s: Session): Boolean {
        if (isRunning) return true
        if (activity.checkSelfPermission(HAND_TRACKING) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            log("手の追跡：許可が無い（adb shell pm grant jp.smdlab.puckphone.host $HAND_TRACKING）")
            return false
        }
        val configured = runCatching { s.configure(s.config.copy(handTracking = HandTrackingMode.BOTH)) }
            .getOrElse { e -> log("手の追跡：設定できない: $e"); return false }
        if (configured !is SessionConfigureSuccess) {
            log("手の追跡：設定できない: $configured")
            return false
        }
        session = s
        listOf(Hand.left(s), Hand.right(s)).forEachIndexed { i, hand -> if (hand != null) jobs += follow(hand, hands[i]) }
        if (jobs.isEmpty()) {
            log("手の追跡：手が無い")
            stop()
            return false
        }
        return true
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        hands.forEach { it.set(null) }
        session?.let { s -> runCatching { s.configure(s.config.copy(handTracking = HandTrackingMode.DISABLED)) } }
        session = null
    }

    private fun follow(hand: Hand, into: AtomicReference<Pair<DoubleArray, DoubleArray?>?>): Job = activity.lifecycleScope.launch {
        try {
            hand.state.collect { state ->
                val tracked = state.trackingState == TrackingState.TRACKING
                fun at(joint: HandJointType) = (if (tracked) state.handJoints[joint] else null)?.translation
                    ?.let { doubleArrayOf(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }?.takeIf { p -> p.all { it.isFinite() } }
                into.set(at(HandJointType.INDEX_TIP)?.let { it to at(HandJointType.PALM) })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("手の追跡：止まった: $e")
            into.set(null)
        }
    }

    companion object {
        const val HAND_TRACKING = "android.permission.HAND_TRACKING"
    }
}
