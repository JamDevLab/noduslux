package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProToolsTest {
    private fun search(limit: Int): MtuSearch {
        val s = MtuSearch()
        while (true) { val size = s.next() ?: break; s.report(size, size <= limit) }
        return s
    }

    @Test fun mtuFullSizeNeedsOneProbe() {
        val s = search(1472)
        assertEquals(1500, s.mtu)
        assertEquals(1, s.probes)
    }

    @Test fun mtuFindsLargestPassingPayload() {
        for (limit in listOf(0, 1, 1280 - 28, 1372, 1471)) assertEquals(limit + 28, search(limit).mtu)
        assertEquals(true, search(1372).probes <= 12)
    }

    @Test fun mtuNullWhenNothingPasses() = assertNull(search(-1).mtu)

    @Test fun hostPort() {
        assertEquals("example.com" to 443, HostPort.parse("example.com", 443))
        assertEquals("example.com" to 8443, HostPort.parse(" example.com:8443 ", 443))
        assertNull(HostPort.parse("example.com:0", 443))
        assertNull(HostPort.parse("example.com:abc", 443))
        assertNull(HostPort.parse("::1", 443))
        assertNull(HostPort.parse("", 443))
    }

    @Test fun certDaysAndQuality() {
        val day = 86_400_000L
        assertEquals(31, CertMath.daysLeft(31 * day + 5, 0))
        assertEquals(-1, CertMath.daysLeft(-5, 0))
        assertEquals(Quality.GOOD, CertMath.quality(31))
        assertEquals(Quality.FAIR, CertMath.quality(30))
        assertEquals(Quality.FAIR, CertMath.quality(8))
        assertEquals(Quality.POOR, CertMath.quality(7))
        assertEquals(Quality.POOR, CertMath.quality(-3))
    }

    @Test fun distinguishedName() {
        val dn = "CN=example.com,O=Ex\\, Inc,C=US"
        assertEquals("example.com", CertMath.attribute(dn, "CN"))
        assertEquals("Ex, Inc", CertMath.attribute(dn, "O"))
        assertNull(CertMath.attribute(dn, "OU"))
        assertEquals("R3", CertMath.display("CN=R3,O=Let's Encrypt,C=US"))
        assertEquals("Acme", CertMath.display("O=Acme,C=DE"))
    }

    @Test fun httpTarget() {
        assertEquals("https://example.com", HttpTarget.normalize(" example.com "))
        assertEquals("http://192.168.1.1:8080/a?b=1", HttpTarget.normalize("http://192.168.1.1:8080/a?b=1"))
        assertNull(HttpTarget.normalize("ftp://example.com"))
        assertNull(HttpTarget.normalize("javascript:alert(1)"))
        assertNull(HttpTarget.normalize("exa mple.com"))
        assertNull(HttpTarget.normalize(""))
        assertEquals(Quality.GOOD, HttpTarget.quality(204))
        assertEquals(Quality.FAIR, HttpTarget.quality(301))
        assertEquals(Quality.POOR, HttpTarget.quality(404))
        assertEquals(Quality.POOR, HttpTarget.quality(503))
        assertEquals(Quality.UNKNOWN, HttpTarget.quality(100))
    }

    @Test fun mdnsTypes() {
        assertEquals("_http._tcp", MdnsTypes.normalize("_http._tcp."))
        assertEquals("Printer (IPP)", MdnsTypes.label("_ipp._tcp."))
        assertEquals("_foo._udp", MdnsTypes.label("_foo._udp."))
        assertEquals(11, MdnsTypes.BROWSE.size)
    }

    private val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: http://192.168.178.1:49000/igddesc.xml\r\n" +
        "SERVER: Linux/5.4 UPnP/1.0 FRITZ!Box 7590 UPnP/1.0\r\nst: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n" +
        "USN: uuid:abc::urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n"

    @Test fun ssdpParse() {
        val h = Ssdp.parse(reply)
        assertEquals("http://192.168.178.1:49000/igddesc.xml", h["LOCATION"])
        assertEquals("Linux/5.4 UPnP/1.0 FRITZ!Box 7590 UPnP/1.0", h["SERVER"])
        assertEquals("urn:schemas-upnp-org:device:InternetGatewayDevice:1", h["ST"])
    }

    @Test fun ssdpGroupsBySender() {
        val other = reply.replace("InternetGatewayDevice", "WANDevice")
        val tv = "HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n\r\n"
        val devices = Ssdp.group(listOf("192.168.178.20" to tv, "192.168.178.1" to reply, "192.168.178.1" to other, "192.168.178.1" to reply))
        assertEquals(listOf("192.168.178.1", "192.168.178.20"), devices.map { it.ip })
        assertEquals(2, devices[0].types.size)
        assertEquals("Linux/5.4 UPnP/1.0 FRITZ!Box 7590 UPnP/1.0", devices[0].server)
        assertNull(devices[1].server)
    }

    @Test fun tcpPayload() {
        assertArrayEquals("hi\r\n".toByteArray(), TcpPayload.encode("hi", true))
        assertArrayEquals("hi".toByteArray(), TcpPayload.encode("hi", false))
        assertEquals("OK·a\n·", TcpPayload.printable(byteArrayOf(0x4F, 0x4B, 0x00, 0x61, 0x0A, 0xFF.toByte())))
    }
}
