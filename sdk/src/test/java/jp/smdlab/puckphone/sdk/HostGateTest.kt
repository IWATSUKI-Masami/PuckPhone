package jp.smdlab.puckphone.sdk

import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostGateTest {
    private var asked = 0
    private val gate = HostGate { uid ->
        asked++
        when (uid) {
            HOST, REINSTALLED -> listOf(P.HOST_PACKAGE)
            LOOKALIKE -> listOf(P.HOST_PACKAGE + ".fake", "x." + P.HOST_PACKAGE)
            else -> emptyList()
        }
    }

    @Test
    fun `PuckPhone may attach, and then touch`() {
        assertTrue(gate.lets(P.MSG_ATTACH, HOST))
        assertTrue(gate.lets(P.MSG_TOUCH, HOST))
    }

    @Test
    fun `another app may not attach, whatever its name is like`() {
        assertFalse(gate.lets(P.MSG_ATTACH, LOOKALIKE))
        assertFalse(gate.lets(P.MSG_ATTACH, UNKNOWN))
    }

    @Test
    fun `another app may not touch or detach the screens PuckPhone shows`() {
        gate.lets(P.MSG_ATTACH, HOST)
        assertFalse(gate.lets(P.MSG_TOUCH, LOOKALIKE))
        assertFalse(gate.lets(P.MSG_DETACH, LOOKALIKE))
    }

    @Test
    fun `another app's attempt does not shut PuckPhone out`() {
        gate.lets(P.MSG_ATTACH, HOST)
        gate.lets(P.MSG_ATTACH, LOOKALIKE)
        assertTrue(gate.lets(P.MSG_TOUCH, HOST))
    }

    @Test
    fun `PuckPhone installed again attaches with its new uid, and the old one is out`() {
        gate.lets(P.MSG_ATTACH, HOST)
        assertTrue(gate.lets(P.MSG_ATTACH, REINSTALLED))
        assertTrue(gate.lets(P.MSG_TOUCH, REINSTALLED))
        assertFalse(gate.lets(P.MSG_TOUCH, HOST))
    }

    @Test
    fun `nothing is let in before an attach, nor without a sender`() {
        assertFalse(gate.lets(P.MSG_TOUCH, HOST))
        assertFalse(gate.lets(P.MSG_TOUCH, NO_SENDER))
        assertFalse(gate.lets(P.MSG_ATTACH, NO_SENDER))
    }

    @Test
    fun `the system is asked at an attach only, not for each touch`() {
        gate.lets(P.MSG_ATTACH, HOST)
        repeat(100) { gate.lets(P.MSG_TOUCH, HOST) }
        assertEquals(1, asked)
    }

    private companion object {
        const val HOST = 10101
        const val LOOKALIKE = 10102
        const val UNKNOWN = 10103
        const val REINSTALLED = 10104
        /** [android.os.Message.sendingUid] of a message that did not come through a Messenger. */
        const val NO_SENDER = -1
    }
}
