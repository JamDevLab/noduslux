package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun dev(address: String, name: String?, rssi: Int, connectable: Boolean = true, seen: Long = 0) =
    BleDevice(address, name, rssi, null, null, connectable, seen)

class BleNamesTest {
    @Test fun namesAssignedNumbers() {
        assertEquals("Apple", BleNames.company(0x004C))
        assertEquals("Samsung", BleNames.company(0x0075))
        assertNull(BleNames.company(0x7FFF))
        assertEquals(0x180F, BleNames.short("0000180f-0000-1000-8000-00805f9b34fb"))
        assertEquals("180F", BleNames.shortText("0000180F-0000-1000-8000-00805F9B34FB"))
        assertNull(BleNames.short("6e400001-b5a3-f393-e0a9-e50e24dcca9e"))
        assertEquals("Battery", BleNames.service("0000180f-0000-1000-8000-00805f9b34fb"))
        assertEquals("Nordic UART", BleNames.service("6E400001-B5A3-F393-E0A9-E50E24DCCA9E"))
        assertEquals("Battery Level", BleNames.characteristic("00002a19-0000-1000-8000-00805f9b34fb"))
        assertEquals("Client Configuration (CCCD)", BleNames.descriptor("00002902-0000-1000-8000-00805f9b34fb"))
        // A 128-bit UUID that only ends like the base UUID is not a 16-bit one.
        assertNull(BleNames.short("1234180f-0000-1000-8000-00805f9b34fb"))
    }

    @Test fun appearanceUsesTheCategory() {
        assertEquals("Phone", BleNames.appearance(0x0040))
        assertEquals("Watch", BleNames.appearance(0x00C1)) // 0x00C0 = watch, sub-type 1
        assertNull(BleNames.appearance(0))
    }
}

class BleAdvertisementTest {
    // flags, appearance 0x0341 (cycling), complete local name "AB"
    private val raw = byteArrayOf(2, 0x01, 0x06, 3, 0x19, 0x41, 0x03, 3, 0x09, 'A'.code.toByte(), 'B'.code.toByte())

    @Test fun parsesStructuresAndAppearance() {
        val s = Ble.adStructures(raw)
        assertEquals(listOf(0x01, 0x19, 0x09), s.map { it.first })
        assertEquals(0x0341, Ble.appearanceOf(raw))
        assertNull(Ble.appearanceOf(byteArrayOf(2, 0x01, 0x06)))
    }

    @Test fun malformedLengthStopsParsing() {
        assertEquals(1, Ble.adStructures(byteArrayOf(2, 0x01, 0x06, 9, 0x19, 0x41)).size)
        assertTrue(Ble.adStructures(byteArrayOf(0, 1, 2)).isEmpty())
    }

    @Test fun intervalAveragesAndIgnoresGaps() {
        assertEquals(100, Ble.interval(null, 100))
        assertEquals(110, Ble.interval(100, 150))
        assertEquals(100, Ble.interval(100, 9_000)) // missed packets
        assertEquals(100, Ble.interval(100, 0))
    }

    @Test fun addressHintFromTopBits() {
        assertEquals(AddressHint.PRIVATE, Ble.addressHint("6A:11:22:33:44:02"))
        assertEquals(AddressHint.STATIC, Ble.addressHint("F0:11:22:33:44:04"))
        assertEquals(AddressHint.UNKNOWN, Ble.addressHint("24:6F:28:AA:BB:CC"))
        assertEquals(AddressHint.UNKNOWN, Ble.addressHint("xx"))
    }
}

class BleListTest {
    private val devices = listOf(
        dev("a", "Zeta", -50, seen = 100_000), dev("b", null, -60, connectable = false, seen = 100_000),
        dev("c", "alpha", -75, seen = 90_000), dev("d", "Mid", -90, seen = 100_000),
    ).associateBy { it.address }
    private val order = listOf("a", "b", "c", "d")

    private fun ids(f: BleFilter = BleFilter(), s: BleSort = BleSort.SIGNAL) = BleList.arrange(order, devices, f, s).map { it.address }

    @Test fun filtersCombine() {
        assertEquals(listOf("a", "b", "c", "d"), ids())
        assertEquals(listOf("a", "c", "d"), ids(BleFilter(named = true)))
        assertEquals(listOf("a", "c", "d"), ids(BleFilter(connectable = true)))
        assertEquals(listOf("a", "b"), ids(BleFilter(strong = true)))
        assertEquals(listOf("a"), ids(BleFilter(named = true, strong = true)))
    }

    @Test fun sorts() {
        assertEquals(listOf("c", "d", "a", "b"), ids(s = BleSort.NAME)) // case-insensitive, unnamed last
        // 5 s steps: a, b and d share a step and keep the signal order, c is older.
        assertEquals(listOf("a", "b", "d", "c"), ids(s = BleSort.LAST_SEEN))
    }

    @Test fun barsFollowSignal() {
        assertEquals(listOf(4, 3, 2, 1), listOf(-40, -60, -75, -95).map(BleList::bars))
    }
}

class GattFormatTest {
    @Test fun hexRoundTrip() {
        assertEquals("0A FF 00", GattFormat.hex(byteArrayOf(10, -1, 0)))
        assertArrayEquals(byteArrayOf(10, -1), GattFormat.fromHex("0a ff"))
        assertArrayEquals(byteArrayOf(10, -1), GattFormat.fromHex("0x0AFF"))
        assertNull(GattFormat.fromHex("0A F"))
        assertNull(GattFormat.fromHex("zz"))
        assertNull(GattFormat.fromHex("  "))
    }

    @Test fun textNeedsValidPrintableUtf8() {
        assertEquals("Grüße", GattFormat.text("Grüße".toByteArray()))
        assertEquals("abc", GattFormat.text(byteArrayOf(97, 98, 99, 0, 0)))
        assertNull(GattFormat.text(byteArrayOf(0x01, 0x02)))
        assertNull(GattFormat.text(byteArrayOf(0xC3.toByte()))) // truncated UTF-8
        assertNull(GattFormat.text(byteArrayOf()))
        assertNull(GattFormat.text(byteArrayOf(87))) // battery level 87 is not "W"
    }

    @Test fun decodesWellKnownCharacteristics() {
        assertEquals("87 %", GattFormat.decode(0x2A19, byteArrayOf(87)))
        assertEquals("ESP", GattFormat.decode(0x2A29, "ESP".toByteArray()))
        assertEquals("21.50 °C", GattFormat.decode(0x2A6E, byteArrayOf(0x66, 0x08)))
        assertEquals("-12 dBm", GattFormat.decode(0x2A07, byteArrayOf(-12)))
        assertEquals("72 bpm", GattFormat.decode(0x2A37, byteArrayOf(0x00, 72)))
        assertEquals("300 bpm", GattFormat.decode(0x2A37, byteArrayOf(0x01, 0x2C, 0x01)))
        assertNull(GattFormat.decode(0x2A37, byteArrayOf(0x01, 72))) // 16-bit flag but 1 byte
        assertNull(GattFormat.decode(0x2A19, byteArrayOf()))
        assertNull(GattFormat.decode(0x1234, byteArrayOf(1)))
        assertNull(GattFormat.decode(null, byteArrayOf(1)))
    }

    @Test fun propertiesFromFlags() {
        assertEquals(listOf(GattProp.READ, GattProp.NOTIFY), GattFormat.props(0x12))
        assertEquals(listOf(GattProp.WRITE_NO_RESPONSE, GattProp.WRITE), GattFormat.props(0x0C))
        assertTrue(GattFormat.props(0).isEmpty())
    }
}
