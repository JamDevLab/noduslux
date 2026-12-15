package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceTypeTest {
    private fun guess(e: DeviceEvidence) = DeviceTypes.guess(e)

    @Test fun gatewayAndSelf() {
        assertEquals(DeviceType.ROUTER, guess(DeviceEvidence(isGateway = true, ports = listOf(9100))))
        assertEquals(DeviceType.ROUTER, guess(DeviceEvidence(ssdpTypes = listOf("urn:schemas-upnp-org:device:InternetGatewayDevice:1"))))
        assertEquals(DeviceType.PHONE, guess(DeviceEvidence(isSelf = true)))
    }

    @Test fun byServicesAndPorts() {
        assertEquals(DeviceType.PRINTER, guess(DeviceEvidence(mdnsTypes = listOf("_ipp._tcp"))))
        assertEquals(DeviceType.PRINTER, guess(DeviceEvidence(ports = listOf(80, 9100))))
        assertEquals(DeviceType.CAMERA, guess(DeviceEvidence(ports = listOf(554))))
        assertEquals(DeviceType.TV, guess(DeviceEvidence(mdnsTypes = listOf("_googlecast._tcp"), ports = listOf(8009))))
        assertEquals(DeviceType.SPEAKER, guess(DeviceEvidence(mdnsTypes = listOf("_raop._tcp"))))
        assertEquals(DeviceType.IOT, guess(DeviceEvidence(mdnsTypes = listOf("_hap._tcp"))))
        assertEquals(DeviceType.PHONE, guess(DeviceEvidence(ports = listOf(62078))))
        assertEquals(DeviceType.COMPUTER, guess(DeviceEvidence(ports = listOf(445, 139))))
        assertEquals(DeviceType.NAS, guess(DeviceEvidence(ports = listOf(22, 80))))
        assertEquals(DeviceType.TV, guess(DeviceEvidence(ssdpTypes = listOf("urn:schemas-upnp-org:device:MediaRenderer:1"))))
    }

    @Test fun byNameAndVendor() {
        assertEquals(DeviceType.LAPTOP, guess(DeviceEvidence(name = "LAPTOP-AB12", ports = listOf(445))))
        assertEquals(DeviceType.COMPUTER, guess(DeviceEvidence(name = "DESKTOP-AB12")))
        assertEquals(DeviceType.TABLET, guess(DeviceEvidence(name = "Toms-iPad")))
        assertEquals(DeviceType.PHONE, guess(DeviceEvidence(name = "android-4f3a")))
        assertEquals(DeviceType.VR, guess(DeviceEvidence(name = "Quest-3")))
        assertEquals(DeviceType.CONSOLE, guess(DeviceEvidence(vendor = "Sony", name = "PS5-123")))
        assertEquals(DeviceType.NAS, guess(DeviceEvidence(vendor = "Synology Incorporated")))
        assertEquals(DeviceType.UNKNOWN, guess(DeviceEvidence(vendor = "Panasonic Corporation")))
        assertEquals(DeviceType.UNKNOWN, guess(DeviceEvidence()))
    }

    @Test fun keyRoundTrip() {
        DeviceType.entries.forEach { assertEquals(it, DeviceType.fromKey(it.key)) }
        assertEquals(null, DeviceType.fromKey("zzz"))
    }
}
