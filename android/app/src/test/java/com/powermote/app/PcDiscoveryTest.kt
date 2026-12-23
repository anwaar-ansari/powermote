package com.powermote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PcDiscoveryTest {

    @Test
    fun parsesReplyFromServer() {
        val pc = PcDiscovery.parseReply(
            """{"service":"powermote","version":1,"hostname":"STUDIO-PC","port":8765,"addresses":["192.168.1.50","192.0.2.20"]}""",
            fallbackAddress = "10.0.0.9",
        )
        assertEquals("STUDIO-PC", pc?.hostname)
        assertEquals("192.168.1.50", pc?.address)
        assertEquals(8765, pc?.port)
        assertEquals(listOf("192.168.1.50", "192.0.2.20"), pc?.addresses)
        assertEquals("192.168.1.50:8765", pc?.displayAddress)
    }

    @Test
    fun fallsBackToPacketAddressAndDefaultName() {
        val pc = PcDiscovery.parseReply("""{"service":"powermote","port":9000}""", fallbackAddress = "10.0.0.9")
        assertEquals("PC", pc?.hostname)
        assertEquals("10.0.0.9", pc?.address)
        assertEquals(9000, pc?.port)
    }

    @Test
    fun ignoresOtherServicesGarbageAndBadPorts() {
        assertNull(PcDiscovery.parseReply("""{"service":"other","port":8765,"hostname":"X"}""", "10.0.0.9"))
        assertNull(PcDiscovery.parseReply("not json", "10.0.0.9"))
        assertNull(PcDiscovery.parseReply("""{"service":"powermote","port":0,"hostname":"X"}""", "10.0.0.9"))
        assertNull(PcDiscovery.parseReply("""{"service":"powermote","port":8765}""", null))
        assertNull(PcDiscovery.parseReply("""{"port":8765}""", "10.0.0.9"))
    }

    @Test
    fun skipsBlankAddresses() {
        val pc = PcDiscovery.parseReply(
            """{"service":"powermote","port":8765,"addresses":["", "  ", "192.168.1.5"]}""",
            fallbackAddress = "10.0.0.9",
        )
        assertEquals("192.168.1.5", pc?.address)
        assertEquals(listOf("192.168.1.5"), pc?.addresses)
    }
}
