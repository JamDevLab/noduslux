package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric because org.json is only a stub on the plain JVM.
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class DeviceProbeTest {
    private fun values(l: List<ProbeLine>, f: ProbeField) = l.filter { it.field == f }.map { it.value }

    @Test fun titleIsCollapsed() {
        assertEquals("FRITZ!Box 7590", DeviceProbes.htmlTitle("<html><HEAD><title>\n  FRITZ!Box\n 7590 </title>"))
        assertNull(DeviceProbes.htmlTitle("<html>no title</html>"))
    }

    @Test fun selfSignedHasNoIssuer() {
        val l = DeviceProbes.tlsLines("TLS :443", "CN=router", "CN=router", 1_798_761_600_000L)
        assertEquals(listOf(ProbeField.CERT_SUBJECT, ProbeField.CERT_SELF_SIGNED, ProbeField.CERT_EXPIRES), l.map { it.field })
        assertEquals("2027-01-01", l.last().value)
        assertEquals("CN=Lets", values(DeviceProbes.tlsLines("TLS", "CN=a", "CN=Lets", 0), ProbeField.CERT_ISSUER).single())
    }

    @Test fun bannerKeepsFirstPrintableLine() {
        assertEquals("SSH-2.0-OpenSSH_9.6", DeviceProbes.bannerLine("SSH-2.0-OpenSSH_9.6\r\nrest".toByteArray()))
        assertEquals("login:", DeviceProbes.bannerLine(byteArrayOf(0xFF.toByte(), 0xFD.toByte(), 0x18, 0x0A) + "login:".toByteArray()))
        assertNull(DeviceProbes.bannerLine(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x01)))
    }

    @Test fun snmpSkipsMissingObjects() {
        val m = SnmpMessage(Snmp.V2C, "public", Snmp.RESPONSE, 1, 0, 0, listOf(
            VarBind("1.3.6.1.2.1.1.1.0", SnmpValue.Str("Linux nas 5.15".toByteArray())),
            VarBind("1.3.6.1.2.1.1.3.0", SnmpValue.TimeTicks(8_640_000)),
            VarBind("1.3.6.1.2.1.1.4.0", SnmpValue.NoSuchInstance),
            VarBind("1.3.6.1.2.1.1.5.0", SnmpValue.Str("nas".toByteArray())),
        ))
        val l = DeviceProbes.snmpLines(m)
        assertEquals(listOf(ProbeField.SYS_DESCR, ProbeField.SYS_UPTIME, ProbeField.SYS_NAME), l.map { it.field })
        assertEquals("1d 00:00:00", values(l, ProbeField.SYS_UPTIME).single())
    }

    /** Builds an IPP response: header, one attribute group, end tag. */
    private fun ippResponse(vararg attrs: Triple<Int, String, ByteArray>): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        o.write(byteArrayOf(1, 1, 0, 0, 0, 0, 0, 1, 4))
        for ((tag, name, v) in attrs) {
            o.write(tag); o.write(name.length shr 8); o.write(name.length); o.write(name.toByteArray()); o.write(v.size shr 8); o.write(v.size); o.write(v)
        }
        o.write(3)
        return o.toByteArray()
    }
    private fun int(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    @Test fun ippReadsModelStateAndInk() {
        val r = ippResponse(
            Triple(0x41, "printer-make-and-model", "Brother HL-L2350DW".toByteArray()),
            Triple(0x23, "printer-state", int(3)),
            Triple(0x42, "marker-names", "Black".toByteArray()), Triple(0x42, "", "Drum".toByteArray()),
            Triple(0x21, "marker-levels", int(80)), Triple(0x21, "", int(-2)),
        )
        val l = DeviceProbes.ippLines(r)
        assertEquals("Brother HL-L2350DW", values(l, ProbeField.MODEL).single())
        assertEquals("idle", values(l, ProbeField.STATE).single())
        assertEquals(listOf("Black: 80 %"), values(l, ProbeField.SUPPLY))
    }

    @Test fun ippGarbageGivesNothing() {
        assertTrue(DeviceProbes.ippLines(byteArrayOf(1, 1, 0, 0, 0, 0, 0, 1, 4, 0x41, 0, 9)).isEmpty())
        assertTrue(DeviceProbes.ippRequest("ipp://1.2.3.4:631/ipp/print").size > 50)
    }

    @Test fun jsonReplies() {
        assertEquals(listOf("Wohnzimmer", "1.56.500000", "F4:F5:D8:00:11:22"),
            DeviceProbes.eurekaLines("""{"name":"Wohnzimmer","build_version":"1.56.500000","mac_address":"F4:F5:D8:00:11:22"}""").map { it.value })
        assertEquals(listOf("SHSW-1", "v1.14.0", "AABBCCDDEEFF"), DeviceProbes.shellyLines("""{"type":"SHSW-1","mac":"AABBCCDDEEFF","fw":"v1.14.0","auth":false}""").map { it.value })
        val t = DeviceProbes.tasmotaLines("""{"Status":{"DeviceName":"Steckdose"},"StatusFWR":{"Version":"13.1.0","Hardware":"ESP8266EX"},"StatusNET":{"Mac":"AA:BB:CC:00:11:22"}}""")
        assertEquals(listOf("Steckdose", "13.1.0", "ESP8266EX", "AA:BB:CC:00:11:22"), t.map { it.value })
        assertEquals(ProbeField.MODEL, DeviceProbes.hueLines("""{"name":"Hue Bridge","modelid":"BSB002","swversion":"1962097030","bridgeid":"001788FFFE123456"}""")[1].field)
        assertTrue(DeviceProbes.shellyLines("<html>not json</html>").isEmpty())
    }

    @Test fun sonosAndEsphome() {
        val l = DeviceProbes.sonosLines("<root><device><modelName>Sonos One</modelName><roomName>Küche</roomName><softwareVersion>16.2</softwareVersion></device></root>")
        assertEquals(listOf("Küche", "Sonos One", "16.2"), l.map { it.value })
        val info = HostInfo(mdns = listOf(MdnsService("lamp", "_esphomelib._tcp", "192.168.1.9", 6053, mapOf("version" to "2024.5.0", "board" to "esp32dev", "mac" to "aabbccddeeff"))))
        assertEquals(listOf("lamp", "2024.5.0", "esp32dev", "aabbccddeeff"), DeviceProbes.esphomeLines(info).map { it.value })
    }

    @Test fun planFollowsPortsAndHints() {
        assertTrue(DeviceProbes.plan(emptyList(), null, null, DeviceType.UNKNOWN).isEmpty())
        val web = DeviceProbes.plan(listOf(22, 80, 443), null, "ds220", DeviceType.NAS)
        assertEquals(setOf(Probe.WEB, Probe.SSH, Probe.SNMP), web)
        assertEquals(listOf(443 to true, 80 to false).sortedBy { it.first }, DeviceProbes.webPorts(listOf(443, 80), null).sortedBy { it.first })
        assertTrue(Probe.SHELLY in DeviceProbes.plan(listOf(80), null, "shelly1-ABC", DeviceType.IOT))
        assertTrue(Probe.CAST in DeviceProbes.plan(listOf(8008), null, null, DeviceType.TV))
        assertTrue(Probe.SONOS in DeviceProbes.plan(emptyList(), null, "Sonos Play:1", DeviceType.SPEAKER))
        assertFalse(Probe.SHELLY in DeviceProbes.plan(listOf(80), null, "fritz.box", DeviceType.ROUTER))
    }
}
