package jp.smdlab.puckphone.host

import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 3D models an app stands on the puck's screen and moves there (the maze's walls and ball), one per slot. An app
 * gives places in its screen's pixels (x right, y down, z out of the screen) and builds the models in pixels too
 * (+y up the screen, +z out of it), so they keep to the screen however large the system shows it.
 */
class PuckScene(
    private val session: Session,
    private val scope: CoroutineScope,
    private val screen: PanelEntity,
    private val widthPx: Int,
    private val heightPx: Int,
    private val log: (String) -> Unit,
) {
    private class Slot(var at: Vector3, var loading: Job? = null, var entity: GltfModelEntity? = null, var model: GltfModel? = null)

    private val slots = mutableMapOf<String, Slot>()

    /** Puts [glb] in [key]'s slot (replacing what was there) at ([x], [y], [z]) px. */
    fun put(key: String, glb: ByteArray, x: Float, y: Float, z: Float) {
        remove(key)
        if (slots.size >= MAX_SLOTS) return log("puck 3D $key: no room (at most $MAX_SLOTS models)")
        val slot = Slot(Vector3(x, y, z))
        slots[key] = slot
        slot.loading = scope.launch {
            try {
                val model = GltfModel.create(session, glb, "puck-$key-${glb.contentHashCode()}")
                // Taken away while it loaded: closed here, as the slot is no longer there to close it
                if (slots[key] !== slot) return@launch model.close()
                slot.model = model
                val e = GltfModelEntity.create(session, model)
                e.parent = screen
                e.setScale(metresPerPx())
                slot.entity = e
                place(e, slot.at)
                log("puck 3D $key: shown (${glb.size} bytes)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The glb comes from another app: a bad one must not bring the host down
                log("puck 3D $key: failed: $e")
            }
        }
    }

    /** Moves [key]'s model to ([x], [y], [z]) px; one still loading goes there once shown. */
    fun move(key: String, x: Float, y: Float, z: Float) {
        val slot = slots[key] ?: return
        slot.at = Vector3(x, y, z)
        slot.entity?.let { place(it, slot.at) }
    }

    /** Takes every model away (and stops any still loading). */
    fun clear() {
        slots.keys.toList().forEach(::remove)
    }

    private fun remove(key: String) {
        val slot = slots.remove(key) ?: return
        slot.loading?.cancel()
        slot.entity?.dispose()
        slot.model?.close()
    }

    /** The screen panel's own units (before the scale that fits it to the face) per pixel. */
    private fun metresPerPx(): Float = screen.size.width / widthPx

    private fun place(e: GltfModelEntity, at: Vector3) {
        val m = metresPerPx()
        e.setPose(Pose(Vector3((at.x - widthPx / 2f) * m, (heightPx / 2f - at.y) * m, at.z * m + LIFT_M)))
    }

    private companion object {
        /** Just above the screen, so a model's base does not flicker into the panel. */
        const val LIFT_M = 0.002f
        /** A runaway app cannot fill the host with models. */
        const val MAX_SLOTS = 8
    }
}
