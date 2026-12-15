package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetToolsTest {
    @Test fun whoisReferralFromIpAndTld() {
        assertEquals("whois.arin.net", WhoisParse.referral("% IANA WHOIS server\n\ninetnum: 8.0.0.0 - 8.255.255.255\nrefer:        whois.arin.net\n"))
        assertEquals("whois.verisign-grs.com", WhoisParse.referral("domain: COM\nwhois:        whois.verisign-grs.com\n"))
        assertNull(WhoisParse.referral("% no match\n"))
        assertNull(WhoisParse.referral("refer: -evil host\n"))
    }

    @Test fun whoisDomainFields() {
        val text = """
            Domain Name: EXAMPLE.COM
            Registrar: RESERVED-Internet Assigned Numbers Authority
            Creation Date: 1995-08-14T04:00:00Z
            Registry Expiry Date: 2026-08-13T04:00:00Z
            Name Server: A.IANA-SERVERS.NET
            Name Server: B.IANA-SERVERS.NET
            Name Server: a.iana-servers.net
            >>> Last update <<<
        """.trimIndent()
        val f = WhoisParse.fields(text)
        assertEquals("RESERVED-Internet Assigned Numbers Authority", f.first { it.first == "registrar" }.second)
        assertEquals("1995-08-14T04:00:00Z", f.first { it.first == "created" }.second)
        assertEquals("2026-08-13T04:00:00Z", f.first { it.first == "expires" }.second)
        assertEquals(listOf("a.iana-servers.net", "b.iana-servers.net"), f.filter { it.first == "nameserver" }.map { it.second })
    }

    @Test fun whoisIpFieldsKeepFirstHit() {
        val f = WhoisParse.fields("% comment\ninetnum: 193.0.0.0 - 193.0.7.255\nnetname: RIPE-NCC\ncountry: NL\ncountry: DE\norg-name: RIPE NCC\n")
        assertEquals(listOf("cidr", "netname", "country", "org"), f.map { it.first })
        assertEquals("NL", f.first { it.first == "country" }.second)
    }

    @Test fun cloudflareTrace() {
        val t = CloudflareTrace.parse("fl=1f1\nip=203.0.113.7\nts=1.2\ncolo=FRA\nloc=DE\nwarp=off\n")
        assertEquals(TraceInfo("203.0.113.7", "DE", "FRA", "off"), t)
        assertEquals(TraceInfo(null, null, null, null), CloudflareTrace.parse("garbage"))
    }

    @Test fun dnsQueryBytes() {
        val q = DnsPacket.query(0x1234, "a.de")
        assertArrayEquals(
            byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1, 'a'.code.toByte(), 2, 'd'.code.toByte(), 'e'.code.toByte(), 0, 0, 1, 0, 1),
            q,
        )
    }

    @Test fun dnsReplyParsing() {
        val ok = byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 2, 0, 0, 0, 0)
        val r = DnsPacket.parse(ok)!!
        assertEquals(0, r.rcode); assertEquals(2, r.answers)
        assertTrue(DnsPacket.answered(r, 0x1234))
        assertFalse(DnsPacket.answered(r, 0x9999))
        val nx = byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x83.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)
        assertTrue(DnsPacket.answered(DnsPacket.parse(nx), 0x1234))
        val servfail = byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x82.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)
        assertFalse(DnsPacket.answered(DnsPacket.parse(servfail), 0x1234))
        assertNull(DnsPacket.parse(byteArrayOf(1, 2, 3)))
        assertNull(DnsPacket.parse(DnsPacket.query(1, "a.de"))) // a query, not a response
    }

    @Test fun resolverSortAndDedup() {
        val a = ResolverStat("A", "1", listOf(30.0, 10.0, 20.0), emptyList(), 0)
        val b = ResolverStat("B", "2", listOf(5.0, 7.0), listOf(40.0), 1)
        val dead = ResolverStat("C", "3", emptyList(), emptyList(), 5)
        assertEquals(listOf("B", "A", "C"), DnsBench.sort(listOf(dead, a, b)).map { it.name })
        assertEquals(20.0, a.median)
        assertEquals(6.0, b.median)
        val list = DnsBench.resolvers(listOf("192.168.1.1", "8.8.8.8"), "System")
        assertEquals("System", list.first().first)
        assertEquals(1, list.count { it.second == "8.8.8.8" })
        assertEquals(DnsBench.PUBLIC.size + 1, list.size)
    }

    @Test fun medianAndJitter() {
        assertNull(Stats.median(emptyList()))
        assertEquals(3.0, Stats.median(listOf(5.0, 1.0, 3.0))!!, 0.0)
        assertEquals(2.5, Stats.median(listOf(1.0, 2.0, 3.0, 4.0))!!, 0.0)
        assertEquals(3.0, Stats.jitter(listOf(10.0, 13.0, 10.0, 13.0))!!, 0.0)
        assertNull(Stats.jitter(listOf(1.0)))
    }

    @Test fun rateMath() {
        // 12.5 MB in one second = 100 Mbit/s
        assertEquals(100.0, Rate.mbps(12_500_000, 1_000_000_000), 1e-9)
        assertEquals(0.0, Rate.mbps(10, 0), 0.0)
        assertEquals(400_000, Rate.nextSize(100_000, 100_000_000, 100_000_000))
        assertEquals(100_000_000, Rate.nextSize(50_000_000, 100_000_000, 100_000_000))
        assertEquals(1_000_000, Rate.nextSize(1_000_000, 2_000_000_000, 100_000_000))
    }

    @Test fun rateMeterReportsPerInterval() {
        val m = RateMeter(500_000_000, 0)
        assertNull(m.update(1_000, 100_000_000))
        assertEquals(100.0, m.update(6_250_000, 500_000_000)!!, 1e-9)
        assertNull(m.update(7_000_000, 700_000_000))
        assertEquals(200.0, m.update(18_750_000, 1_000_000_000)!!, 1e-9)
    }

    @Test fun iperfCookieAndFraming() {
        val c = Iperf.cookie()
        assertEquals(37, c.size)
        assertEquals(0, c.last().toInt())
        assertTrue(c.dropLast(1).all { it.toInt().toChar() in 'a'..'z' || it.toInt().toChar() in '2'..'7' })
        val framed = Iperf.frame("""{"a":1}""")
        assertArrayEquals(byteArrayOf(0, 0, 0, 7), framed.copyOf(4))
        assertEquals(7, Iperf.frameLength(framed))
        assertEquals(300, Iperf.frameLength(byteArrayOf(0, 0, 1, 44)))
    }

    @Test fun iperfParams() {
        val up = Iperf.params(10, reverse = false)
        assertTrue(up.contains(""""tcp":true""") && up.contains(""""time":10""") && up.contains(""""parallel":1"""))
        assertFalse(up.contains("reverse"))
        assertTrue(Iperf.params(10, reverse = true).contains(""""reverse":true"""))
        assertNotNull(Iperf.results(1000, 10.0))
        assertEquals(-1, Iperf.ACCESS_DENIED.toByte().toInt())
    }
}
