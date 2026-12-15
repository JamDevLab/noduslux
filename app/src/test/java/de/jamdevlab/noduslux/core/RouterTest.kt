package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterTest {
    @Test fun digestMatchesRfc2617Example() {
        val h = Digest.header(
            "Digest realm=\"testrealm@host.com\", qop=\"auth,auth-int\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", opaque=\"5ccc069c403ebaf9f0171e9517f40e41\"",
            "Mufasa", "Circle Of Life", "GET", "/dir/index.html", nc = 1, cnonce = "0a4f113b",
        )!!
        assertTrue(h, "response=\"6629fae49393a05397450978507c4ef1\"" in h)
        assertTrue("nc=00000001" in h && "qop=auth," in h + ",")
    }

    @Test fun digestRejectsBasicAndOtherAlgorithms() {
        assertNull(Digest.header("Basic realm=\"x\"", "u", "p", "GET", "/"))
        assertNull(Digest.header("Digest realm=\"x\", nonce=\"n\", algorithm=SHA-256", "u", "p", "GET", "/"))
    }

    @Test fun envelopeEscapesArguments() {
        val x = Soap.envelope("urn:x:service:S:1", "Act", listOf("NewA" to "a<b&c"))
        assertTrue("<u:Act xmlns:u=\"urn:x:service:S:1\"><NewA>a&lt;b&amp;c</NewA></u:Act>" in x)
    }

    @Test fun parsesResponseAndFault() {
        val ok = "<s:Envelope><s:Body><u:R xmlns:u=\"t\"><NewUpstreamCurrRate>1024</NewUpstreamCurrRate><NewStatus>Up</NewStatus><NewEmpty></NewEmpty></u:R></s:Body></s:Envelope>"
        assertEquals(mapOf("NewUpstreamCurrRate" to "1024", "NewStatus" to "Up", "NewEmpty" to ""), Soap.values(ok))
        val fault = "<s:Fault><faultstring>UPnPError</faultstring><detail><UPnPError><errorCode>606</errorCode><errorDescription>Action not authorized</errorDescription></UPnPError></detail></s:Fault>"
        assertEquals(SoapFault(606, "Action not authorized"), Soap.fault(fault))
        assertNull(Soap.fault(ok))
    }

    private val desc = """<root><URLBase>http://192.0.2.1:49000/</URLBase><device><serviceList>
        <service><serviceType>urn:dslforum-org:service:WANDSLInterfaceConfig:1</serviceType><controlURL>/upnp/control/wandslifconfig1</controlURL></service>
        <service><serviceType>urn:dslforum-org:service:WLANConfiguration:2</serviceType><controlURL>/upnp/control/wlanconfig2</controlURL></service>
        </serviceList></device></root>"""

    @Test fun findsServicesAndResolvesUrls() {
        val s = Soap.services(desc)
        assertEquals(2, s.size)
        assertEquals("/upnp/control/wandslifconfig1", Soap.find(s, "WANDSLInterfaceConfig:1")?.controlUrl)
        assertNull(Soap.find(s, "WLANConfiguration:1"))
        assertEquals("http://192.0.2.1:49000/upnp/control/x", Soap.resolve("http://192.0.2.1:49000/tr64desc.xml", "/upnp/control/x"))
    }

    @Test fun formatsDsl() {
        val b = Fritz.dsl(
            mapOf("NewStatus" to "Up", "NewDownstreamCurrRate" to "108544", "NewUpstreamCurrRate" to "40000", "NewDownstreamNoiseMargin" to "63", "NewDownstreamAttenuation" to "135"),
            mapOf("NewCRCErrors" to "12", "NewATUCCRCErrors" to "3", "NewErroredSecs" to "7"),
        )
        val m = b.rows.toMap()
        assertEquals("108.5 Mbit/s", m[RouterField.SYNC_DOWN])
        assertEquals("6.3 dB", m[RouterField.SNR_DOWN])
        assertEquals("13.5 dB", m[RouterField.ATTEN_DOWN])
        assertEquals("12 / 3", m[RouterField.CRC])
        assertNull(m[RouterField.FEC])
    }

    @Test fun formatsDurationAndBytes() {
        assertEquals("1 d 2 h 3 min", Fritz.duration(86_400 + 7_200 + 180))
        assertEquals("1.5 MB", Fritz.bytes(1_572_864))
    }

    @Test fun parsesHostList() {
        val xml = "<List><Item><IPAddress>192.0.2.20</IPAddress><MACAddress>AA:BB:CC:00:11:22</MACAddress><HostName>nas</HostName><InterfaceType>Ethernet</InterfaceType><Active>1</Active></Item>" +
            "<Item><IPAddress></IPAddress><HostName>x</HostName></Item><Item><IPAddress>192.0.2.21</IPAddress><MACAddress>AA:BB:CC:00:11:33</MACAddress><HostName>tv</HostName><Active>0</Active></Item></List>"
        val hosts = Fritz.hostList(xml)
        assertEquals(listOf("nas", "tv"), hosts.map { it.name })
        assertEquals(listOf(true, false), hosts.map { it.active })
    }

    @Test fun parsesCalls() {
        val xml = "<root><Call><Id>1</Id><Type>1</Type><Caller>0301234</Caller><Called>0409999</Called><Name>Anna</Name><Date>03.12.26 18:30</Date><Duration>0:05</Duration></Call>" +
            "<Call><Type>3</Type><Caller>0409999</Caller><Called>0305555</Called><Date>03.12.26 18:00</Date><Duration>0:12</Duration></Call>" +
            "<Call><Type>2</Type><Caller>0307777</Caller><Date>02.12.26 09:00</Date><Duration>0:00</Duration></Call></root>"
        val calls = Fritz.calls(xml)
        assertEquals(listOf(CallType.IN, CallType.OUT, CallType.MISSED), calls.map { it.type })
        assertEquals(listOf("0301234", "0305555", "0307777"), calls.map { it.number })
        assertEquals(1, Fritz.calls(xml, max = 1).size)
    }

    private fun dev(ip: String, user: String? = null, mac: String? = null) = KnownDevice(ip, null, 1, 2, userName = user, mac = mac)

    @Test fun appliesNamesByIpOrMacWithoutOverwriting() {
        val hosts = listOf(FritzHost("nas", "192.0.2.20", "AA:BB:CC:00:11:22", true, ""), FritzHost("tv", "192.0.2.99", "aa-bb-cc-00-11-33", true, ""), FritzHost("mine", "192.0.2.30", "", true, ""))
        val (out, n) = Fritz.applyNames(listOf(dev("192.0.2.20"), dev("192.0.2.40", mac = "AA:BB:CC:00:11:33"), dev("192.0.2.30", user = "Typed"), dev("192.0.2.50")), hosts)
        assertEquals(2, n)
        assertEquals(listOf("nas", "tv", "Typed", null), out.map { it.userName })
        assertEquals("AA:BB:CC:00:11:22", out[0].mac)
    }

    private fun reply(ip: String, st: String, loc: String) = ip to "HTTP/1.1 200 OK\r\nST: $st\r\nLOCATION: $loc\r\n\r\n"

    @Test fun picksGatewayIgdAndRefusesForeignLocation() {
        val igd = Igd.TARGETS[0]
        val replies = listOf(
            reply("192.0.2.5", igd, "http://192.0.2.5:5000/d.xml"),
            reply("192.0.2.1", igd, "http://192.0.2.1:49000/igddesc.xml"),
            reply("192.0.2.7", igd, "http://198.51.100.9/evil.xml"),
            reply("192.0.2.1", "upnp:rootdevice", "http://192.0.2.1:49000/other.xml"),
        )
        assertEquals("http://192.0.2.1:49000/igddesc.xml", Igd.location(replies, "192.0.2.1"))
        assertEquals("http://192.0.2.5:5000/d.xml", Igd.location(replies, null))
        assertNull(Igd.location(replies.drop(2), "192.0.2.7"))
    }

    @Test fun mapsPortMapping() {
        val m = Igd.mapping(mapOf("NewProtocol" to "TCP", "NewExternalPort" to "8080", "NewInternalClient" to "192.0.2.20", "NewInternalPort" to "80", "NewEnabled" to "1", "NewPortMappingDescription" to "web", "NewLeaseDuration" to "0"))
        assertEquals(PortMapping("TCP", "8080", "192.0.2.20", "80", true, "web", "", 0), m)
    }
}
