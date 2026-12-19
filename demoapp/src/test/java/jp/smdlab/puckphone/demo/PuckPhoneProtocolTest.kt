package jp.smdlab.puckphone.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PuckPhoneProtocolTest {

    @Test
    fun `a declared space screen size is read`() {
        assertEquals(1280 to 720, PuckPhoneProtocol.parseSize("1280x720"))
        assertEquals(800 to 600, PuckPhoneProtocol.parseSize(" 800 x 600 "))
    }

    @Test
    fun `no or a broken declaration means no space screen`() {
        assertNull(PuckPhoneProtocol.parseSize(null))
        assertNull(PuckPhoneProtocol.parseSize(""))
        assertNull(PuckPhoneProtocol.parseSize("1280"))
        assertNull(PuckPhoneProtocol.parseSize("0x720"))
        assertNull(PuckPhoneProtocol.parseSize("99999x720"))
        assertNull(PuckPhoneProtocol.parseSize("1280x720x3"))
    }
}
