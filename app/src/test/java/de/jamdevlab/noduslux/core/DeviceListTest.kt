package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceListTest {
    private fun v(ip: String, name: String?, seen: Long = 0, kind: String? = null, user: String? = null, override: String? = null) =
        DeviceView(KnownDevice(ip, name, 0, seen, kind = kind, userName = user, kindOverride = override), online = true, isNew = false)

    private val list = listOf(v("10.0.0.10", "tv", 5, "tv"), v("10.0.0.9", null, 9), v("10.0.0.2", "Alpha", 1, "phone"))
    private fun type(d: DeviceView) = DeviceList.typeOf(d.device, null, null)

    @Test fun sorts() {
        assertEquals(listOf("10.0.0.2", "10.0.0.9", "10.0.0.10"), DeviceList.sort(list, DeviceSort.IP, ::type).map { it.device.ip })
        assertEquals(listOf("10.0.0.2", "10.0.0.10", "10.0.0.9"), DeviceList.sort(list, DeviceSort.NAME, ::type).map { it.device.ip })
        assertEquals(listOf("10.0.0.9", "10.0.0.10", "10.0.0.2"), DeviceList.sort(list, DeviceSort.SEEN, ::type).map { it.device.ip })
        assertEquals(listOf("10.0.0.2", "10.0.0.10", "10.0.0.9"), DeviceList.sort(list, DeviceSort.TYPE, ::type).map { it.device.ip })
    }

    @Test fun typeOrder() {
        assertEquals(DeviceType.TABLET, DeviceList.typeOf(v("1.1.1.1", null, kind = "phone", override = "tablet").device, "1.1.1.1", null))
        assertEquals(DeviceType.ROUTER, DeviceList.typeOf(v("1.1.1.1", null, kind = "phone").device, "1.1.1.1", null))
        assertEquals(DeviceType.PHONE, DeviceList.typeOf(v("1.1.1.2", null).device, null, "1.1.1.2"))
        assertEquals(DeviceType.UNKNOWN, DeviceList.typeOf(v("1.1.1.3", null, kind = "bogus").device, null, null))
    }

    @Test fun userNameBeatsResolvedName() {
        assertEquals("Mine", v("1.1.1.1", "auto", user = "Mine").device.displayName)
    }

    @Test fun search() {
        assertTrue(DeviceList.matches(list[0], "TV 10.0", "TV / media"))
        assertTrue(DeviceList.matches(list[1], "", "x"))
        assertFalse(DeviceList.matches(list[2], "tv", "Phone"))
    }
}
