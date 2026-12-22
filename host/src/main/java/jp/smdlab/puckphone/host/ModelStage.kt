package jp.smdlab.puckphone.host

import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol

/**
 * Shows the one 3D model a phone app asked for: standing on the puck's screen, or large in space.
 * Models are kept loaded by key, so flicking one out and back does not load it again.
 */
class ModelStage(
    private val session: Session,
    private val scope: CoroutineScope,
    private val puckScreen: Entity,
    private val space: Entity,
    /** Where a model of the given size stands in space (its base), read when it is placed. */
    private val spaceBase: (Float) -> Pose,
    private val log: (String) -> Unit,
) {
    private val models = mutableMapOf<String, GltfModel>()
    private var entity: GltfModelEntity? = null
    private var loading: Job? = null

    fun show(key: String, glb: ByteArray, where: Int, sizeM: Float) {
        hide()
        loading = scope.launch {
            try {
                val model = models[key] ?: load(key, glb)
                val e = GltfModelEntity.create(session, model)
                try {
                    place(e, where, sizeM)
                } catch (t: Throwable) {
                    e.dispose()
                    throw t
                }
                entity = e
                log("model $key: shown ${if (where == PuckPhoneProtocol.WHERE_PUCK) "on the puck" else "in space"}, %.2f m".format(sizeM))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The glb comes from another app: a bad one must not bring the host down
                log("model $key: failed: $e")
            }
        }
    }

    private suspend fun load(key: String, glb: ByteArray): GltfModel {
        val model = GltfModel.create(session, glb, key)
        if (models.size >= MAX_MODELS) closeModels() // nothing is shown now: show() hid it first
        models[key] = model
        return model
    }

    /** Takes the model away, and stops one still loading. */
    fun hide() {
        loading?.cancel()
        loading = null
        entity?.dispose()
        entity = null
    }

    /** Another app was chosen: its models (and keys) are not this one's. */
    fun forget() {
        hide()
        closeModels()
    }

    private fun closeModels() {
        models.values.forEach(GltfModel::close)
        models.clear()
    }

    /** Scales the model so its largest side is [sizeM], its base on the puck's screen or at the space base. */
    private fun place(e: GltfModelEntity, where: Int, sizeM: Float) {
        val box = e.getGltfModelBoundingBox()
        val half = box.halfExtents
        val largest = 2f * maxOf(half.width, half.height, half.depth)
        val scale = if (largest > 0f) sizeM / largest else 1f
        e.setScale(scale)
        // The model's base centre, scaled, is what stands on the ground
        val base = Vector3(box.center.x * scale, box.min.y * scale, box.center.z * scale)
        if (where == PuckPhoneProtocol.WHERE_PUCK) {
            // On the puck panel: its +z points out of the screen, so the model's up (+y) turns to +z
            e.parent = puckScreen
            val upOutOfScreen = Quaternion.fromAxisAngle(Vector3(1f, 0f, 0f), STAND_UP_DEGREES)
            e.setPose(Pose(upOutOfScreen * Vector3(-base.x, -base.y, -base.z) + Vector3(0f, 0f, LIFT_M), upOutOfScreen))
        } else {
            e.parent = space
            val at = spaceBase(sizeM)
            e.setPose(Pose(at.translation - at.rotation * base, at.rotation))
        }
    }

    fun close() = forget()

    private companion object {
        const val STAND_UP_DEGREES = 90f
        const val MAX_MODELS = 8
        /** Just above the screen, so the model's base does not flicker into the panel. */
        const val LIFT_M = 0.002f
    }
}
