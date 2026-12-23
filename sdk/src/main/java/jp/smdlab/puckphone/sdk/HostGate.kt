package jp.smdlab.puckphone.sdk

import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P

/**
 * Lets in PuckPhone's messages only: any app can bind the service, as it is exported. Who sent a message is told by
 * the system ([android.os.Message.sendingUid]), not by the sender.
 * PuckPhone is known by its package name, which only one installed app can have; it cannot be told from an app that
 * took the name on a device without PuckPhone, as everyone builds and signs PuckPhone themselves.
 */
internal class HostGate(private val packagesOf: (uid: Int) -> List<String>) {

    /** Who attached a screen, and is PuckPhone. */
    private var hostUid: Int? = null

    fun lets(what: Int, sendingUid: Int): Boolean {
        if (what != P.MSG_ATTACH) return sendingUid == hostUid
        if (P.HOST_PACKAGE !in packagesOf(sendingUid)) return false
        hostUid = sendingUid
        return true
    }
}
