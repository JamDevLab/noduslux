package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanNamesTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun bestFollowsPriorityAndSkipsIp() {
        val names = mapOf(NameSource.DNS to "host.fritz.box", NameSource.NETBIOS to "DESKTOP-1", NameSource.MDNS to "192.168.1.5")
        assertEquals("DESKTOP-1", LanNames.best(names, "192.168.1.5"))
        assertEquals("tv", LanNames.best(names + (NameSource.USER to "tv")))
        assertNull(LanNames.best(emptyMap()))
        assertEquals("Living-Room", LanNames.clean("Living-Room.local."))
    }

    @Test fun nbnsQueryMatchesKnownBytes() {
        val q = Nbns.statusQuery(0x1234)
        assertEquals(50, q.size)
        assertArrayEquals(bytes(0x12, 0x34, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0x20, 'C'.code, 'K'.code), q.copyOf(15))
        // 15 encoded NULs are "AA", then terminator, type NBSTAT (0x21), class IN.
        assertArrayEquals(bytes(0, 0, 0x21, 0, 1), q.copyOfRange(45, 50))
    }

    @Test fun nbnsParsesNameAndMac() {
        val head = bytes(0x12, 0x34, 0x84, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0xC0, 0x0C, 0, 0x21, 0, 1, 0, 0, 0, 0, 0, 0)
        fun entry(n: String, suffix: Int, flags: Int) = n.padEnd(15).toByteArray() + bytes(suffix, flags, 0)
        val body = bytes(2) + entry("WORKGROUP", 0, 0x80) + entry("DESKTOP-1", 0, 0x04) + bytes(0xAA, 0xBB, 0xCC, 0x01, 0x02, 0x03)
        val r = Nbns.parse(head + body)
        assertEquals("DESKTOP-1", r.name)
        assertEquals("aa:bb:cc:01:02:03", r.mac)
        assertNull(Nbns.parse(head + bytes(1) + entry("X", 0, 0) + ByteArray(6)).mac) // all-zero MAC (Samba)
        assertNull(Nbns.parse(bytes(1, 2, 3)).name)
    }

    @Test fun reverseQueryBytes() {
        assertEquals("5.1.168.192.in-addr.arpa", DnsWire.reverseName("192.168.1.5"))
        assertNull(DnsWire.reverseName("nope"))
        val q = DnsWire.query(0, "5.1.168.192.in-addr.arpa", DnsWire.PTR, unicast = true)
        assertEquals(42, q.size)
        assertArrayEquals(bytes(0, 0x0C, 0x80, 1), q.copyOfRange(q.size - 4, q.size))
    }

    @Test fun parsesPtrWithCompressionSrvTxtAndA() {
        val name = bytes(0xC0, 0x0C) // pointer to the question name at offset 12
        val head = bytes(0, 0, 0x84, 0, 0, 1, 0, 4, 0, 0, 0, 0)
        val q = bytes(1, '5'.code, 0) + bytes(0, 12, 0, 1)
        // PTR answer: target "tv" + pointer-free label, ttl 120.
        val target = bytes(2, 't'.code, 'v'.code, 5, 'l'.code, 'o'.code, 'c'.code, 'a'.code, 'l'.code, 0)
        val ptr = name + bytes(0, 12, 0, 1, 0, 0, 0, 120, 0, target.size) + target
        val txt = bytes(7, 'm'.code, 'd'.code, '='.code, 'T'.code, 'V'.code, 'X'.code, 'Y'.code)
        val srv = name + bytes(0, 33, 0, 1, 0, 0, 0, 120, 0, 10, 0, 0, 0, 0, 0x1F, 0x49) + bytes(2, 'a'.code, 'b'.code, 0)
        val a = name + bytes(0, 1, 0, 1, 0, 0, 0, 120, 0, 4, 192, 168, 1, 5)
        val t = name + bytes(0, 16, 0, 1, 0, 0, 0, 120, 0, txt.size) + txt
        val recs = DnsWire.parse(head + q + ptr + srv + a + t)
        assertEquals("tv.local", recs[0].text)
        assertEquals(8009, recs[1].port)
        assertEquals("ab", recs[1].text)
        assertEquals("192.168.1.5", recs[2].text)
        assertEquals("TVXY", recs[3].txt["md"])
        assertEquals(emptyList<DnsRecord>(), DnsWire.parse(bytes(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))) // a query
    }

    @Test fun pointerLoopAndTruncationAreSafe() {
        val loop = bytes(0, 0, 0x84, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0xC0, 0x0C, 0, 1, 0, 1, 0, 0, 0, 0, 0, 0)
        assertEquals(emptyList<DnsRecord>(), DnsWire.parse(loop))
    }
}
