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

/** One hand seen now: its index fingertip, palm's centre and thumb tip, each null when not seen. */
class HandJoints(val tip: DoubleArray?, val palm: DoubleArray?, val thumb: DoubleArray?)

/**
 * Both hands' index fingertips (and thumbs) from the glasses' hand tracking, in the world (perception space), while tracked:
 * read by the puck screen's cursor and by aligning by finger. On the main thread; the tips are updated from the
 * hand tracking's flows.
 */
class Fingertips(
    private val activity: ComponentActivity,
    private val log: (String) -> Unit,
) {
    private val jobs = ArrayList<Job>()
    /** Each hand's joints, read together so a frame never pairs one hand's old and new joints. */
    private val hands = listOf(AtomicReference<HandJoints?>(null), AtomicReference<HandJoints?>(null))
    private var session: Session? = null

    val isRunning: Boolean
        get() = jobs.isNotEmpty()

    /** The tips seen now, in the world. */
    fun inWorld(): List<DoubleArray> = hands.mapNotNull { it.get()?.tip }

    /** Each hand seen now, in the world. */
    fun handsInWorld(): List<HandJoints> = hands.mapNotNull { it.get() }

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

    private fun follow(hand: Hand, into: AtomicReference<HandJoints?>): Job = activity.lifecycleScope.launch {
        try {
            hand.state.collect { state ->
                val tracked = state.trackingState == TrackingState.TRACKING
                fun at(joint: HandJointType) = (if (tracked) state.handJoints[joint] else null)?.translation
                    ?.let { doubleArrayOf(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }?.takeIf { p -> p.all { it.isFinite() } }
                // A hand holding the puck may hide its index finger and still show its thumb
                val joints = HandJoints(at(HandJointType.INDEX_TIP), at(HandJointType.PALM), at(HandJointType.THUMB_TIP))
                into.set(joints.takeIf { it.tip != null || it.thumb != null })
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
