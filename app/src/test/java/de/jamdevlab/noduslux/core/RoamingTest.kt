package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoamingTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // RSN: version 1, CCMP group, one CCMP pairwise, AKM list given.
    private fun rsn(vararg akm: Int): ByteArray {
        val head = b(1, 0, 0x00, 0x0F, 0xAC, 4, 1, 0, 0x00, 0x0F, 0xAC, 4, akm.size, 0)
        return head + akm.flatMap { listOf(0x00, 0x0F, 0xAC, it) }.map { it.toByte() }.toByteArray()
    }

    @Test fun neighborReportBitIsK() {
        assertTrue(RoamingIe.parse(listOf(70 to b(0x02, 0, 0, 0, 0))).k)
        assertFalse(RoamingIe.parse(listOf(70 to b(0x01, 0, 0, 0, 0))).k)
    }

    @Test fun bssTransitionBit19IsV() {
        // Bit 19 = octet 2, bit 3.
        assertTrue(RoamingIe.parse(listOf(127 to b(0, 0, 0x08, 0))).v)
        assertFalse(RoamingIe.parse(listOf(127 to b(0, 0, 0x04, 0))).v)
        // A short element must not crash.
        assertFalse(RoamingIe.parse(listOf(127 to b(0xFF, 0xFF))).v)
    }

    @Test fun mobilityDomainOrFtAkmIsR() {
        assertTrue(RoamingIe.parse(listOf(54 to b(0x12, 0x34, 0x01))).r)
        assertTrue(RoamingIe.parse(listOf(48 to rsn(2, 4))).r)
        assertFalse(RoamingIe.parse(listOf(48 to rsn(2, 8))).r)
        assertFalse(RoamingIe.rsnHasFt(b(1, 0, 0)))
        assertEquals(RoamingSupport(false, false, false), RoamingIe.parse(emptyList()))
    }

    private fun net(ssid: String?, bssid: String) = WifiNet(ssid, bssid, -50, 2412, 2412, 20, Security.WPA2)

    @Test fun groupsVirtualBssidsAndCountsNodes() {
        // Same chip: last nibble and the locally administered bit differ only.
        assertEquals(ApGroups.apKey("38:10:d5:aa:bb:c1"), ApGroups.apKey("3a:10:d5:aa:bb:cf"))
        assertNull(ApGroups.apKey("nonsense"))
        val nets = listOf(
            net("Home", "38:10:d5:aa:bb:c1"), net("Home", "3a:10:d5:aa:bb:c2"), net("Home", "dc:15:c8:01:02:03"),
            net("Solo", "00:11:22:33:44:51"), net("Solo", "00:11:22:33:44:52"), net(null, "aa:aa:aa:aa:aa:a1"),
        )
        assertEquals(mapOf("Home" to 2), ApGroups.meshNodes(nets))
    }
}
