package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PingParserTest {
    @Test
    fun parsesReplyAndSummary() {
        assertEquals("1.1.1.1", PingParser.resolvedAddress("PING one.one.one.one (1.1.1.1) 56(84) bytes of data."))
        assertEquals(PingReply(1, 57, 12.3), PingParser.reply("64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=12.3 ms"))
        assertEquals(PingReply(3, 64, 0.84), PingParser.reply("64 bytes from fe80::1%wlan0: icmp_seq=3 ttl=64 time=0.84 ms"))
        assertEquals(2, PingParser.noAnswer("no answer yet for icmp_seq=2"))
        assertEquals(PingSummary(4, 3, 25.0), PingParser.summary("4 packets transmitted, 3 received, 25% packet loss, time 3004ms"))
        assertNull(PingParser.reply("--- 1.1.1.1 ping statistics ---"))
        assertNull(PingParser.reply("From 192.168.1.1 icmp_seq=1 Destination Host Unreachable"))
    }

    @Test
    fun statistics() {
        val s = PingStats(listOf(PingReply(1, 64, 10.0), PingReply(2, 64, 14.0), PingReply(3, 64, 12.0)), sent = 4)
        assertEquals(25.0, s.lossPercent, 1e-9)
        assertEquals(10.0, s.minMs!!, 1e-9)
        assertEquals(12.0, s.avgMs!!, 1e-9)
        assertEquals(3.0, s.jitterMs!!, 1e-9)
        assertNull(PingStats().avgMs)
    }

    @Test
    fun hostValidationBlocksOptions() {
        assertTrue(isValidHost("example.org"))
        assertTrue(isValidHost("192.168.178.1"))
        assertTrue(isValidHost("fe80::1%wlan0"))
        assertFalse(isValidHost("-f 1.1.1.1"))
        assertFalse(isValidHost("1.1.1.1; reboot"))
        assertFalse(isValidHost(""))
    }
}

class Ipv4Test {
    @Test
    fun parseAndFormat() {
        assertEquals("192.168.178.34", Ipv4.format(Ipv4.parse("192.168.178.34")!!))
        assertNull(Ipv4.parse("256.1.1.1"))
        assertNull(Ipv4.parse("1.2.3"))
        assertNull(Ipv4.parse("01234.1.1.1"))
    }

    @Test
    fun subnetMath() {
        val s = Subnet.parse("192.168.178.34/24")!!
        assertEquals("192.168.178.0/24", s.toString())
        assertEquals("192.168.178.255", Ipv4.format(s.broadcast))
        assertEquals("192.168.178.1", Ipv4.format(s.firstHost))
        assertEquals("192.168.178.254", Ipv4.format(s.lastHost))
        assertEquals(254L, s.hostCount)
        assertEquals(254, s.hosts().count())
        assertTrue(s.contains(Ipv4.parse("192.168.178.200")!!))
        assertFalse(s.contains(Ipv4.parse("192.168.179.1")!!))
        assertEquals(22, Subnet.parse("10.0.0.5 255.255.252.0")!!.prefix)
        assertEquals(2L, Subnet.parse("10.0.0.0/31")!!.hostCount)
        assertEquals(1, Subnet.parse("10.0.0.7")!!.hosts().count())
        assertNull(Subnet.parse("10.0.0.0 255.0.255.0"))
        assertNull(Subnet.parse("10.0.0.0/33"))
    }
}

class WakeOnLanTest {
    @Test
    fun macFormatsAndPacket() {
        val mac = WakeOnLan.parseMac("aa-bb-cc-dd-ee-ff")!!
        assertEquals("AA:BB:CC:DD:EE:FF", WakeOnLan.formatMac(mac))
        assertArrayEquals(mac, WakeOnLan.parseMac("AABB.CCDD.EEFF"))
        assertNull(WakeOnLan.parseMac("AA:BB:CC:DD:EE"))
        assertNull(WakeOnLan.parseMac("GG:BB:CC:DD:EE:FF"))
        val packet = WakeOnLan.magicPacket(mac)
        assertEquals(102, packet.size)
        assertTrue(packet.take(6).all { it == 0xFF.toByte() })
        assertArrayEquals(mac, packet.copyOfRange(96, 102))
    }
}

class PortsTest {
    @Test
    fun parsesSpecs() {
        assertEquals(listOf(22, 80, 8000, 8001, 8002), Ports.parseSpec("80, 22,8000-8002,22"))
        assertNull(Ports.parseSpec("0"))
        assertNull(Ports.parseSpec("70000"))
        assertNull(Ports.parseSpec("90-80"))
        assertEquals(65535, Ports.parseSpec(Ports.ALL)?.size)
        assertNull(Ports.parseSpec("abc"))
        assertNull(Ports.parseSpec(" "))
    }

    @Test
    fun browserUrls() {
        assertEquals("http://192.168.1.5", Ports.browserUrl("192.168.1.5", 80))
        assertEquals("https://nas.local:8443", Ports.browserUrl("nas.local", 8443))
        assertEquals("http://192.168.1.5:3000", Ports.browserUrl("192.168.1.5", 3000))
        assertEquals("http://[fe80::1]:8080", Ports.browserUrl("fe80::1", 8080))
        assertNull(Ports.browserUrl("192.168.1.5", 22))
        assertNull(Ports.browserUrl("192.168.1.5", 445))
    }
}

class TileConfigTest {
    @Test
    fun roundTripKeepsOrderAndAppendsNewTools() {
        val tiles = TileConfig.decode("scan,-ping,unknown,scan")
        assertEquals(ToolId.SCAN, tiles[0].tool)
        assertEquals(Tile(ToolId.PING, visible = false), tiles[1])
        assertEquals(ToolId.entries.count { it.listed }, tiles.size)
        assertEquals(tiles, TileConfig.decode(TileConfig.encode(tiles)))
        assertEquals(TileConfig.DEFAULT, TileConfig.decode(null))
        // A tool added in an update keeps its default: rare ones arrive hidden.
        assertEquals(Tile(ToolId.MTU, visible = false), TileConfig.decode("ping").first { it.tool == ToolId.MTU })
        assertEquals(Tile(ToolId.WIFI, visible = true), TileConfig.decode("ping").first { it.tool == ToolId.WIFI })
    }

    @Test
    fun defaultShowsTwelveToolsInOrder() {
        val shown = TileConfig.DEFAULT.filter { it.visible }.map { it.tool }
        assertEquals(
            listOf(
                ToolId.PING, ToolId.SCAN, ToolId.WIFI, ToolId.BLE, ToolId.SPEEDTEST, ToolId.DNS,
                ToolId.TRACE, ToolId.PORTS, ToolId.PUBLIC_IP, ToolId.TRACKER, ToolId.WOL, ToolId.VPN,
            ),
            shown,
        )
        assertEquals(shown, TileConfig.DEFAULT.take(12).map { it.tool })
        assertEquals(ToolId.entries.count { it.listed }, TileConfig.DEFAULT.size)
        // A stored config from before the change keeps working and gets the new tools appended.
        assertEquals(Tile(ToolId.TRACKER, visible = true), TileConfig.decode("ping").first { it.tool == ToolId.TRACKER })
        assertEquals(Tile(ToolId.CELL, visible = false), TileConfig.decode("ping").first { it.tool == ToolId.CELL })
    }

    @Test
    fun moves() {
        val moved = TileConfig.move(TileConfig.DEFAULT, 0, 2)
        assertEquals(ToolId.PING, moved[2].tool)
        assertEquals(TileConfig.DEFAULT, TileConfig.move(TileConfig.DEFAULT, 0, 99))
    }
}

class DeviceProfileTest {
    @Test
    fun mergeMarksOfflineAndNew() {
        val known = listOf(
            KnownDevice("192.168.1.10", "nas", firstSeen = 1, lastSeen = 1, openPorts = listOf(445)),
            KnownDevice("192.168.1.2", "printer", firstSeen = 1, lastSeen = 1),
        )
        val hits = listOf(ScanHit("192.168.1.10", null, emptyList()), ScanHit("192.168.1.9", "phone", listOf(62078)))
        val result = DeviceProfile.merge(known, hits, now = 5)
        assertEquals(listOf("192.168.1.9", "192.168.1.10", "192.168.1.2"), result.map { it.device.ip })
        val nas = result[1]
        assertTrue(nas.online)
        assertEquals("nas", nas.device.name)
        assertEquals(listOf(445), nas.device.openPorts)
        assertEquals(1L, nas.device.firstSeen)
        assertTrue(result[0].isNew)
        assertFalse(result[2].online)
        assertEquals(1L, result[2].device.lastSeen)
    }

    @Test
    fun firstScanMarksNothingNew() {
        val result = DeviceProfile.merge(emptyList(), listOf(ScanHit("10.0.0.1", null, emptyList())), now = 1)
        assertFalse(result.single().isNew)
    }
}

class DeviceSummaryTest {
    @Test
    fun countsAgainstTheLastScan() {
        val d = listOf(KnownDevice("a", null, 1, 5), KnownDevice("b", null, 5, 5), KnownDevice("c", null, 1, 2))
        org.junit.Assert.assertEquals(DeviceSummary(2, 1, 1, 5), summarize(d))
        // First scan ever: nothing is "new".
        org.junit.Assert.assertEquals(DeviceSummary(1, 0, 0, 5), summarize(listOf(KnownDevice("a", null, 5, 5))))
        org.junit.Assert.assertNull(summarize(emptyList()))
    }
}

class TraceParserTest {
    @Test
    fun routerTargetAndSilence() {
        val router = "From 192.168.178.1 icmp_seq=1 Time to live exceeded"
        assertEquals("192.168.178.1", TraceParser.hop(router))
        assertFalse(TraceParser.reached(router))
        val target = "64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=12.3 ms"
        assertEquals("1.1.1.1", TraceParser.hop(target))
        assertTrue(TraceParser.reached(target))
        assertNull(TraceParser.hop("PING 1.1.1.1 (1.1.1.1) 56(84) bytes of data."))
        assertNull(TraceParser.hop("1 packets transmitted, 0 received, 100% packet loss, time 0ms"))
    }
}
