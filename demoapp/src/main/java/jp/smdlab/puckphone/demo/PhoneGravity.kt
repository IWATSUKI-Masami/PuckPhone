package jp.smdlab.puckphone.demo

import jp.smdlab.puckphone.demo.maze.Vec3

/** Android's gravity sensor reading turned into the PuckPhone screen frame. */
object PhoneGravity {
    /**
     * Android's sensor frame is x right, y up the screen, z out of it, and the gravity sensor reads
     * the push that holds the device up (lying flat: +z). The screen frame is x right, y down the
     * screen, z out of it, and holds the world's gravity itself (lying flat: -z).
     */
    fun toScreenFrame(sensor: FloatArray): Vec3 = Vec3(-sensor[0], sensor[1], -sensor[2])
}
