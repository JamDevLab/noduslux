package de.jamdevlab.noduslux.core

import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import kotlin.random.Random

@Config(sdk = [35])
@RunWith(RobolectricTestRunner::class) // org.json is only a stub on the plain JVM.
class ChecksTest {
    private fun bytes(ip: String) = InetAddress.getByName(ip).address

    @Test fun v6Scopes() {
        assertEquals(V6Scope.GLOBAL, Ipv6Check.scope(bytes("2a02:8071::1")))
        assertEquals(V6Scope.ULA, Ipv6Check.scope(bytes("fd12:3456::1")))
        assertEquals(V6Scope.LINK_LOCAL, Ipv6Check.scope(bytes("fe80::1")))
        assertEquals(V6Scope.OTHER, Ipv6Check.scope(bytes("ff02::1")))
        assertTrue(Ipv6Check.isEui64(bytes("2001:db8::0211:22ff:fe33:4455")))
        assertFalse(Ipv6Check.isEui64(bytes("2001:db8::1")))
    }

    private fun a(scope: V6Scope, prefix: Int, temp: Boolean? = null, eui: Boolean = false) = V6Address("x", scope, prefix, temp, eui)

    @Test fun v6ConfigGuess() {
        assertEquals(V6Config.SLAAC, Ipv6Check.guessConfig(listOf(a(V6Scope.GLOBAL, 64), a(V6Scope.LINK_LOCAL, 64))))
        assertEquals(V6Config.DHCPV6, Ipv6Check.guessConfig(listOf(a(V6Scope.GLOBAL, 128))))
        assertEquals(V6Config.UNKNOWN, Ipv6Check.guessConfig(listOf(a(V6Scope.LINK_LOCAL, 64))))
    }

    @Test fun v6Verdict() {
        val global = listOf(a(V6Scope.GLOBAL, 64))
        assertEquals(V6Verdict.WORKS, Ipv6Check.verdict(global, true))
        assertEquals(V6Verdict.LOCAL_ONLY, Ipv6Check.verdict(global, false))
        assertEquals(V6Verdict.LOCAL_ONLY, Ipv6Check.verdict(listOf(a(V6Scope.ULA, 64)), false))
        assertEquals(V6Verdict.OFF, Ipv6Check.verdict(listOf(a(V6Scope.LINK_LOCAL, 64)), false))
        assertEquals(V6Verdict.OFF, Ipv6Check.verdict(emptyList(), null))
    }

    @Test fun captiveStates() {
        assertEquals(CaptiveState.OPEN, Captive.state(204, false))
        assertEquals(CaptiveState.PORTAL, Captive.state(302, false))
        assertEquals(CaptiveState.PORTAL, Captive.state(200, false))
        assertEquals(CaptiveState.PORTAL, Captive.state(204, true))
        assertEquals(CaptiveState.NO_ANSWER, Captive.state(null, false))
        assertEquals("http://login.example/x", Captive.redirect(302, "http://login.example/x"))
        assertNull(Captive.redirect(200, "http://login.example/x"))
        assertNull(Captive.redirect(302, "intent://evil"))
    }

    private fun reply(t1: Long, t2: Long, t3: Long, mode: Int = 4, stratum: Int = 2, li: Int = 0) = ByteArray(48).also {
        it[0] = ((li shl 6) or (4 shl 3) or mode).toByte(); it[1] = stratum.toByte()
        Sntp.request(t1).copyInto(it, 24, 40, 48)
        Sntp.request(t2).copyInto(it, 32, 40, 48)
        Sntp.request(t3).copyInto(it, 40, 40, 48)
    }

    @Test fun sntpOffsetAndDelay() {
        // Server clock 500 ms ahead, 20 ms each way, 1 ms processing.
        val t1 = 1_700_000_000_000L
        val r = Sntp.parse(reply(t1, t1 + 520, t1 + 521), t1, t1 + 41.0)!!
        assertEquals(500.0, r.offsetMs, 0.01)
        assertEquals(40.0, r.delayMs, 0.01)
        assertEquals(2, r.stratum)
    }

    @Test fun sntpRejectsBadAnswers() {
        val t1 = 1_700_000_000_000L
        assertNull(Sntp.parse(reply(t1, t1, t1, stratum = 0), t1, t1 + 10.0))      // kiss-of-death
        assertNull(Sntp.parse(reply(t1, t1, t1, li = 3), t1, t1 + 10.0))            // unsynchronised
        assertNull(Sntp.parse(reply(t1, t1, t1, mode = 3), t1, t1 + 10.0))          // not a server answer
        assertNull(Sntp.parse(reply(t1 + 5, t1, t1), t1, t1 + 10.0))                // answers another request
        assertNull(Sntp.parse(ByteArray(10), t1, t1 + 10.0))
    }

    @Test fun clockOffsetScale() {
        assertEquals(Quality.GOOD, QualityScale.clockOffsetMs(100.0))
        assertEquals(Quality.FAIR, QualityScale.clockOffsetMs(400.0))
        assertEquals(Quality.POOR, QualityScale.clockOffsetMs(5000.0))
    }

    private val sample = """[{"ip":"89.58.92.90","country":"de","asn":"AS44656 2Provide GmbH","org":"2Provide GmbH","type":"ip"},
        {"ip":"104.22.78.85","country":"de","asn":"AS13335 CloudFlare Inc","org":"CloudFlare Inc","type":"dns"},
        {"ip":"DNS may be leaking.","country":"","asn":"","org":"","type":"conclusion"}]"""

    @Test fun leakParseAndVerdict() {
        val report = DnsLeak.parse(sample)!!
        assertEquals(44656, report.client?.asn)
        assertEquals("DE", report.resolvers.single().country)
        assertEquals(13335, report.resolvers.single().asn)
        assertEquals(LeakVerdict.OTHER, DnsLeak.verdict(report, vpn = false))
        assertEquals(LeakVerdict.VPN_OTHER, DnsLeak.verdict(report, vpn = true))
        val same = report.copy(resolvers = listOf(report.resolvers[0].copy(asn = 44656)))
        assertEquals(LeakVerdict.ISP, DnsLeak.verdict(same, vpn = false))
        assertEquals(LeakVerdict.VPN_MATCH, DnsLeak.verdict(same, vpn = true))
        assertEquals(LeakVerdict.NONE, DnsLeak.verdict(LeakReport(null, emptyList()), vpn = true))
        assertNull(DnsLeak.parse("<html>"))
    }

    @Test fun leakNamesAreUnique() {
        val id = DnsLeak.newId(Random(1))
        assertEquals(16, id.length)
        assertEquals(DnsLeak.LOOKUPS, DnsLeak.names(id).toSet().size)
        assertTrue(DnsLeak.names(id).all { it.endsWith(".$id.bash.ws") })
        assertNotNull(DnsLeak.url(id))
    }

    @Test fun cymruNamesAndParsing() {
        assertEquals("4.3.2.1.origin.asn.cymru.com", Cymru.originName("1.2.3.4"))
        assertNull(Cymru.originName("192.168.1.1"))
        assertNull(Cymru.originName("100.64.0.1"))
        assertFalse(Cymru.isPublicV4("172.20.0.1"))
        assertTrue(Cymru.isPublicV4("172.32.0.1"))
        assertEquals("AS13335.asn.cymru.com", Cymru.asnName(13335))
        val origin = Cymru.parseOrigin("13335 | 1.1.1.0/24 | US | apnic | 2011-08-11")!!
        assertEquals(13335, origin.asn); assertEquals("US", origin.country)
        assertEquals(3320, Cymru.parseOrigin("3320 6453 | 80.0.0.0/12 | DE | ripencc | 1999-01-01")!!.asn)
        assertNull(Cymru.parseOrigin("garbage"))
        assertEquals("CLOUDFLARENET", Cymru.parseName("13335 | US | arin | 2010-07-14 | CLOUDFLARENET, US"))
        assertEquals("DTAG", Cymru.parseName("3320 | DE | ripencc | 1990-01-01 | DTAG Internet service provider operations consulting, DE"))
    }

    @Test fun pathCollapsesRepeats() {
        val dt = AsnInfo(3320, "DTAG", "DE")
        val cf = AsnInfo(13335, "CLOUDFLARENET", "US")
        val path = Cymru.path(listOf(null, dt, dt, null, cf, cf))
        assertEquals("AS3320 DTAG (DE) -> AS13335 CLOUDFLARENET (US)", path.joinToString(" -> ") { it.label })
    }

    @Test fun dnsTxtAnswer() {
        // Response to a TXT query for a.bc: question, then one TXT answer (name by pointer) with two strings.
        val q = DnsPacket.query(7, "a.bc", 16)
        val txt = "ab".toByteArray() + "cde".toByteArray()
        val rdata = byteArrayOf(2) + "ab".toByteArray() + byteArrayOf(3) + "cde".toByteArray()
        val packet = q.copyOf().also { it[2] = 0x81.toByte(); it[3] = 0x80.toByte(); it[7] = 1 } +
            byteArrayOf(0xC0.toByte(), 12, 0, 16, 0, 1, 0, 0, 0, 60, 0, rdata.size.toByte()) + rdata
        assertEquals(listOf(String(txt)), DnsPacket.txtAnswers(packet))
        assertEquals(emptyList<String>(), DnsPacket.txtAnswers(ByteArray(5)))
        assertEquals(16, q[q.size - 3].toInt())
    }
}
