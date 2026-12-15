package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceServicesTest {
    @Test fun upnpDescription() {
        val u = UpnpDesc.parse("<root><device><deviceType>urn:x:device:MediaRenderer:1</deviceType><friendlyName> Living TV </friendlyName><manufacturer>ACME</manufacturer><modelName>X1</modelName></device></root>")
        assertEquals("Living TV", u.friendlyName)
        assertEquals("ACME", u.manufacturer)
        assertNull(u.presentationUrl)
    }

    @Test fun webUrlOnlyForWebPorts() {
        assertEquals("https://10.0.0.2", DeviceServices.webUrl("10.0.0.2", 443, null))
        assertEquals("http://10.0.0.2:8080", DeviceServices.webUrl("10.0.0.2", 8080, null))
        assertEquals("http://10.0.0.2:5000", DeviceServices.webUrl("10.0.0.2", 5000, "_http._tcp"))
        assertNull(DeviceServices.webUrl("10.0.0.2", 22, null))
    }

    @Test fun mdnsFirstThenUncoveredPorts() {
        val info = HostInfo(mdns = listOf(MdnsService("Office", "_ipp._tcp", "10.0.0.2", 631, mapOf("ty" to "LaserJet 400"))))
        val list = DeviceServices.build("10.0.0.2", listOf(80, 631), info)
        assertEquals(listOf("Printer (IPP)", "HTTP"), list.map { it.title })
        assertEquals("Office · LaserJet 400", list[0].detail)
    }
}
