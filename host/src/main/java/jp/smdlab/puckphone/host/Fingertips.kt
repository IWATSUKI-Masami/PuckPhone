package jp.smdlab.puckphone.host

import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.Hand
import androidx.xr.arcore.HandJointType
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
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
    /** Turning the hand tracking on, then following both hands. */
    private var job: Job? = null
    /** Each hand's (index fingertip, palm), read together so a frame never pairs one hand's old and new joints. */
    private val hands = listOf(AtomicReference<Pair<DoubleArray, DoubleArray?>?>(null), AtomicReference<Pair<DoubleArray, DoubleArray?>?>(null))
    private var session: Session? = null

    val isRunning: Boolean
        get() = job != null

    /** The tips seen now, in the world. */
    fun inWorld(): List<DoubleArray> = hands.mapNotNull { it.get()?.first }

    /** Each hand seen now, in the world: its index fingertip and its palm's centre (null when not seen). */
    fun handsInWorld(): List<Pair<DoubleArray, DoubleArray?>> = hands.mapNotNull { it.get() }

    /** Turns the hand tracking on and follows both tips; false (and says why) when it may not. */
    fun start(s: Session): Boolean {
        if (isRunning) return true
        if (activity.checkSelfPermission(HAND_TRACKING) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            log("手の追跡：許可が無い（adb shell pm grant jp.smdlab.puckphone.host $HAND_TRACKING）")
            return false
        }
        session = s
        // Lazy: [job] is set before it may fail and stop
        val following = activity.lifecycleScope.launch(start = CoroutineStart.LAZY) { followBoth(s) }
        job = following
        following.start()
        return true
    }

    private suspend fun followBoth(s: Session) {
        val failure = SessionSettings.change(s) { it.copy(handTracking = HandTrackingMode.BOTH) }
        if (failure != null) {
            log("手の追跡：設定できない: $failure")
            return stop()
        }
        coroutineScope { listOf(Hand.left(s), Hand.right(s)).forEachIndexed { i, hand -> launch { follow(hand, hands[i]) } } }
    }

    fun stop() {
        job?.cancel()
        job = null
        hands.forEach { it.set(null) }
        session?.let { s ->
            SessionSettings.changeLater(s, { log("手の追跡：止められない: $it") }) { it.copy(handTracking = HandTrackingMode.DISABLED) }
        }
        session = null
    }

    private suspend fun follow(hand: Hand, into: AtomicReference<Pair<DoubleArray, DoubleArray?>?>) {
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
