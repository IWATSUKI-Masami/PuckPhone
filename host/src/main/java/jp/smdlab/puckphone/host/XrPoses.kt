package jp.smdlab.puckphone.host

import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene

/** A pose as a transform; null when it is not a usable one. */
fun Pose.toRigid(): Rigid? {
    val r = rotation
    val t = translation
    val values = listOf(r.x, r.y, r.z, r.w, t.x, t.y, t.z)
    if (values.any { !it.isFinite() } || r.x * r.x + r.y * r.y + r.z * r.z + r.w * r.w < MIN_NORM) return null
    return Rigid.fromQuaternion(r.x.toDouble(), r.y.toDouble(), r.z.toDouble(), r.w.toDouble(),
        doubleArrayOf(t.x.toDouble(), t.y.toDouble(), t.z.toDouble()))
}

private const val MIN_NORM = 0.5f

/** A transform to the world (perception space, the tracking's) as a pose in the activity space, where panels are placed. */
fun Session.activityPoseOf(toWorld: Rigid): Pose {
    val q = toWorld.quaternion()
    val t = toWorld.translation
    val inPerception = Pose(Vector3(t[0].toFloat(), t[1].toFloat(), t[2].toFloat()),
        Quaternion(q[0].toFloat(), q[1].toFloat(), q[2].toFloat(), q[3].toFloat()))
    return scene.perceptionSpace.transformPoseTo(inPerception, scene.activitySpace)
}
