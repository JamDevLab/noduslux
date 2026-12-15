package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiAnalysisTest {
    private fun net(ch: Int, rssi: Int, width: Int = 20, band: Band = Band.GHZ_2_4, bssid: String = "b$ch$rssi") =
        frequencyOfChannel(ch, band).let { WifiNet("n", bssid, rssi, it, it, width, Security.WPA2) }

    @Test
    fun channelsAndBands() {
        assertEquals(6, channelOfFrequency(2437))
        assertEquals(14, channelOfFrequency(2484))
        assertEquals(36, channelOfFrequency(5180))
        assertEquals(37, channelOfFrequency(6135))
        assertEquals(Band.GHZ_6, bandOf(6135))
        assertEquals(2437, frequencyOfChannel(6, Band.GHZ_2_4))
    }

    @Test
    fun channelsOfAllThreeBands() {
        assertEquals(1, channelOfFrequency(2412))
        assertEquals(13, channelOfFrequency(2472))
        assertEquals(165, channelOfFrequency(5825))
        assertEquals(1, channelOfFrequency(5955))
        assertEquals(2, channelOfFrequency(5935))
        assertEquals(233, channelOfFrequency(7115))
        assertEquals(null, channelOfFrequency(3000))
        assertEquals(5955, frequencyOfChannel(1, Band.GHZ_6))
        assertEquals(5935, frequencyOfChannel(2, Band.GHZ_6))
        assertEquals(2484, frequencyOfChannel(14, Band.GHZ_2_4))
        assertEquals(5180, frequencyOfChannel(36, Band.GHZ_5))
        assertEquals(Band.GHZ_6, bandOf(5935))
    }

    @Test
    fun summaryPerChannel() {
        val nets = listOf(net(6, -50), net(6, -70), net(1, -80), net(36, -40, band = Band.GHZ_5))
        val s = channelSummary(Band.GHZ_2_4, nets, alsoShow = listOf(11))
        assertEquals(listOf(1, 6, 11), s.map { it.channel })
        assertEquals(listOf(1, 2, 0), s.map { it.count })
        assertEquals(listOf(-80, -50, null), s.map { it.strongest })
        assertEquals(listOf(36), channelSummary(Band.GHZ_5, nets).map { it.channel })
    }

    @Test
    fun chartRangeFollowsTheNetworks() {
        assertEquals(2400f to 2484f, chartRange(Band.GHZ_2_4, emptyList()))
        // 80 MHz around 5210 MHz: 5170..5250 plus 10 MHz margin, widened to the 100 MHz minimum.
        val wide = WifiNet("n", "x", -50, 5180, 5210, 80, Security.WPA2)
        assertEquals(5160f to 5260f, chartRange(Band.GHZ_5, listOf(wide)))
        val (lo, hi) = chartRange(Band.GHZ_6, emptyList())
        assertTrue(hi - lo >= 100f)
        assertTrue(channelTicks(Band.GHZ_5).containsAll(listOf(36, 100, 149, 177)))
        assertEquals(14, channelTicks(Band.GHZ_2_4).size)
    }

    @Test
    fun security() {
        assertEquals(Security.WPA2, WifiAnalysis.securityOf("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"))
        assertEquals(Security.WPA3, WifiAnalysis.securityOf("[RSN-SAE-CCMP][ESS]"))
        assertEquals(Security.WPA2_WPA3, WifiAnalysis.securityOf("[RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals(Security.OWE, WifiAnalysis.securityOf("[RSN-OWE-CCMP][ESS]"))
        assertEquals(Security.WEP, WifiAnalysis.securityOf("[WEP][ESS]"))
        assertEquals(Security.OPEN, WifiAnalysis.securityOf("[ESS]"))
    }

    @Test
    fun recommendsTheQuietChannel() {
        val nets = listOf(net(1, -40), net(2, -60), net(6, -50), net(11, -85))
        assertEquals(11, WifiAnalysis.recommend(Band.GHZ_2_4, nets))
        // Channel 3 overlaps 1 and 6 (20 MHz wide), so it counts for both.
        assertTrue(WifiAnalysis.score(1, Band.GHZ_2_4, listOf(net(3, -50))) > 0)
        assertTrue(WifiAnalysis.score(6, Band.GHZ_2_4, listOf(net(3, -50))) > 0)
        assertEquals(0.0, WifiAnalysis.score(11, Band.GHZ_2_4, listOf(net(3, -50))), 0.0)
        // The own network does not count against its channel.
        assertEquals(0.0, WifiAnalysis.score(6, Band.GHZ_2_4, listOf(net(6, -30, bssid = "own")), ownBssid = "own"), 0.0)
    }

    @Test
    fun wideChannelsBlockNeighbours() {
        // 80 MHz on 36-48 has its centre at channel 42 (5210 MHz).
        val wide = WifiNet("n", "x", -50, 5180, 5210, 80, Security.WPA2)
        assertTrue(WifiAnalysis.score(48, Band.GHZ_5, listOf(wide)) > 0)
        assertEquals(0.0, WifiAnalysis.score(149, Band.GHZ_5, listOf(wide)), 0.0)
        assertEquals(149, WifiAnalysis.recommend(Band.GHZ_5, listOf(wide)))
    }
}

class BleAndVpnTest {
    @Test
    fun nearestDotForTaps() {
        val dots = mapOf("a" to (10f to 10f), "b" to (40f to 10f))
        assertEquals("a", Ble.nearest(dots, 14f, 12f, 24f))
        assertEquals("b", Ble.nearest(dots, 30f, 10f, 24f))
        assertEquals(null, Ble.nearest(dots, 100f, 100f, 24f))
        assertEquals(null, Ble.nearest(emptyMap(), 0f, 0f, 24f))
    }

    @Test
    fun distance() {
        assertEquals(1.0, Ble.distanceMeters(-59), 1e-9)
        assertEquals(10.0, Ble.distanceMeters(-79), 1e-9)
    }

    @Test
    fun vpnRouting() {
        assertEquals(VpnRouting(Tunnel.FULL, Tunnel.FULL), VpnAnalysis.routing(listOf("0.0.0.0/0", "::/0")))
        assertEquals(Tunnel.FULL, VpnAnalysis.routing(listOf("0.0.0.0/1", "128.0.0.0/1")).ipv4)
        assertEquals(VpnRouting(Tunnel.SPLIT, Tunnel.NONE), VpnAnalysis.routing(listOf("10.8.0.0/24", "192.168.50.0/24")))
        // Tailscale exit node with LAN access: everything except the private ranges, plus the tailnet routes.
        val tailscale = listOf(
            "100.64.0.0/10", "fd7a:115c:a1e0::/48",
            "0.0.0.0/5", "8.0.0.0/7", "11.0.0.0/8", "12.0.0.0/6", "16.0.0.0/4", "32.0.0.0/3", "64.0.0.0/2", "128.0.0.0/3",
            "160.0.0.0/5", "168.0.0.0/6", "172.0.0.0/12", "172.32.0.0/11", "172.64.0.0/10", "172.128.0.0/9", "173.0.0.0/8",
            "174.0.0.0/7", "176.0.0.0/4", "192.0.0.0/9", "192.128.0.0/11", "192.160.0.0/13", "192.169.0.0/16", "192.170.0.0/15",
            "192.172.0.0/14", "192.176.0.0/12", "192.192.0.0/10", "193.0.0.0/8", "194.0.0.0/7", "196.0.0.0/6", "200.0.0.0/5",
            "208.0.0.0/4", "2000::/3",
        )
        assertEquals(VpnRouting(Tunnel.FULL, Tunnel.FULL), VpnAnalysis.routing(tailscale))
        assertEquals(null, VpnAnalysis.routeFor("192.168.178.1", tailscale))
        assertEquals("100.64.0.0/10", VpnAnalysis.routeFor("100.101.102.103", tailscale))
        assertEquals("fd7a:115c:a1e0::/48", VpnAnalysis.routeFor("fd7a:115c:a1e0::1", tailscale))
        assertEquals("2000::/3", VpnAnalysis.routeFor("2a00:1450::1", tailscale))
        // only the tailnet: split
        assertEquals(VpnRouting(Tunnel.SPLIT, Tunnel.SPLIT), VpnAnalysis.routing(listOf("100.64.0.0/10", "fd7a:115c:a1e0::/48")))
        val v4only = VpnAnalysis.routing(listOf("0.0.0.0/0"))
        assertTrue(VpnAnalysis.ipv6Leak(v4only, underlyingHasGlobalIpv6 = true))
        assertFalse(VpnAnalysis.ipv6Leak(v4only, underlyingHasGlobalIpv6 = false))
    }
}

class BleStabilityTest {
    @Test
    fun smoothingDampsSingleJumps() {
        assertEquals(-70, Ble.smooth(null, -70))
        assertEquals(-64, Ble.smooth(-70, -50)) // 30 % of a 20 dB jump
        assertEquals(-70, Ble.smooth(-70, -70))
    }

    @Test
    fun orderOnlyChangesOnClearDifferences() {
        val prev = listOf("a", "b", "c")
        // b is 4 dB stronger than a: below the hysteresis, so nothing moves.
        assertEquals(prev, Ble.stableOrder(prev, mapOf("a" to -60, "b" to -56, "c" to -80)))
        // b is 10 dB stronger: it passes a.
        assertEquals(listOf("b", "a", "c"), Ble.stableOrder(prev, mapOf("a" to -60, "b" to -50, "c" to -80)))
        // A new device goes in by strength; a gone one leaves.
        assertEquals(listOf("a", "n", "c"), Ble.stableOrder(prev, mapOf("a" to -60, "n" to -70, "c" to -80)))
        assertEquals(listOf("x", "y"), Ble.stableOrder(emptyList(), mapOf("y" to -80, "x" to -40)))
    }
}

class BleBeaconTest {
    @Test
    fun beaconsAndTrend() {
        assertEquals(BeaconKind.IBEACON, Ble.beaconKind(0x004C, byteArrayOf(0x02, 0x15, 0x01), emptyList()))
        assertEquals(null, Ble.beaconKind(0x004C, byteArrayOf(0x10, 0x05), emptyList()))
        assertEquals(BeaconKind.EDDYSTONE, Ble.beaconKind(null, null, listOf("0000FEAA-0000-1000-8000-00805F9B34FB")))
        assertEquals(1, Ble.trend(-70, -64))
        assertEquals(-1, Ble.trend(-60, -66))
        assertEquals(0, Ble.trend(-60, -62))
        assertEquals(0, Ble.trend(null, -50))
    }
}

class VpnRouteAndCellQualityTest {
    @Test
    fun routeLookup() {
        val split = listOf("10.8.0.0/24", "10.0.0.0/8")
        assertEquals("10.8.0.0/24", VpnAnalysis.routeFor("10.8.0.5", split))
        assertEquals("10.0.0.0/8", VpnAnalysis.routeFor("10.9.0.5", split))
        assertEquals(null, VpnAnalysis.routeFor("192.168.178.1", split))
        assertEquals("0.0.0.0/0", VpnAnalysis.routeFor("8.8.8.8", listOf("0.0.0.0/0")))
        assertEquals(null, VpnAnalysis.routeFor("2001:db8::1", listOf("0.0.0.0/0")))
    }

    @Test
    fun cellQuality() {
        assertEquals(Quality.GOOD, QualityScale.cellRsrq(-9))
        assertEquals(Quality.FAIR, QualityScale.cellRsrq(-11))
        assertEquals(Quality.POOR, QualityScale.cellSinr(-3))
        assertEquals(Quality.UNKNOWN, QualityScale.cellSinr(null))
    }
}
