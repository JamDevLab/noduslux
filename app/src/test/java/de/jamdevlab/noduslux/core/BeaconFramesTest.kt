package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

class BeaconFramesTest {
    @Test fun ibeacon() {
        val f = BeaconFrames.ibeacon("E2C56DB5-DFFB-48D2-B060-D0F5A71096E0", 1, 2, -59)!!
        assertEquals(23, f.size)
        assertArrayEquals(bytes(0x02, 0x15, 0xE2, 0xC5, 0x6D, 0xB5, 0xDF, 0xFB, 0x48, 0xD2, 0xB0, 0x60, 0xD0, 0xF5, 0xA7, 0x10, 0x96, 0xE0, 0, 1, 0, 2, 0xC5), f)
    }

    @Test fun ibeaconRejectsBadInput() {
        assertNull(BeaconFrames.ibeacon("E2C56DB5", 1, 2, -59))
        assertNull(BeaconFrames.ibeacon("E2C56DB5-DFFB-48D2-B060-D0F5A71096E0", 70000, 2, -59))
        assertNull(BeaconFrames.ibeacon("E2C56DB5-DFFB-48D2-B060-D0F5A71096EG", 1, 2, -59))
    }

    @Test fun eddystoneUid() {
        // -59 dBm at 1 m = -18 dBm at 0 m = 0xEE
        val f = BeaconFrames.eddystoneUid("0102030405060708090A", "A1B2C3D4E5F6", -59)!!
        assertArrayEquals(bytes(0x00, 0xEE, 1, 2, 3, 4, 5, 6, 7, 8, 9, 0x0A, 0xA1, 0xB2, 0xC3, 0xD4, 0xE5, 0xF6, 0, 0), f)
        assertNull(BeaconFrames.eddystoneUid("0102", "A1B2C3D4E5F6", -59))
    }

    @Test fun eddystoneUrlSpecExample() {
        // Eddystone spec: http://www.example.com/ -> 00 "example" 00
        val f = BeaconFrames.eddystoneUrl("http://www.example.com/", -59)!!
        assertArrayEquals(bytes(0x10, 0xEE, 0x00) + "example".toByteArray() + bytes(0x00), f)
    }

    @Test fun eddystoneUrlSchemesAndExpansions() {
        assertArrayEquals(bytes(0x10, 0xEE, 0x03) + "goo.gl/x".toByteArray(), BeaconFrames.eddystoneUrl("https://goo.gl/x", -59))
        assertArrayEquals(bytes(0x10, 0xEE, 0x01) + "a".toByteArray() + bytes(0x07), BeaconFrames.eddystoneUrl("https://www.a.com", -59))
        assertArrayEquals(bytes(0x10, 0xEE, 0x02) + "a".toByteArray() + bytes(0x0D), BeaconFrames.eddystoneUrl("http://a.gov", -59))
    }

    @Test fun eddystoneUrlLimits() {
        assertNull(BeaconFrames.eddystoneUrl("ftp://example.com", -59))
        assertNull(BeaconFrames.eddystoneUrl("http://abcdefghijklmnopqr", -59)) // 18 encoded bytes
        assertEquals(20, BeaconFrames.eddystoneUrl("http://abcdefghijklmnopq", -59)!!.size) // 3 header + 17
        assertNull(BeaconFrames.eddystoneUrl("http://a b", -59))
    }
}

class RssiHistoryTest {
    @Test fun dropsOldSamples() {
        val h = RssiHistory(windowMs = 10_000)
        for (t in 0..20) h.add("a", t * 1_000L, -60)
        val s = h.samples("a")
        assertEquals(10_000L, s.first().time)
        assertEquals(11, s.size)
    }

    @Test fun capsSamplesAndDevices() {
        val h = RssiHistory(windowMs = 1_000_000, maxPerDevice = 5, maxDevices = 2)
        for (t in 0 until 10) h.add("a", t.toLong(), -50)
        assertEquals(5, h.samples("a").size)
        h.add("b", 20, -60); h.add("a", 21, -50); h.add("c", 22, -70)
        assertEquals(emptyList<RssiSample>(), h.samples("b")) // stalest device evicted
        assertEquals(1, h.samples("c").size)
        assertEquals(5, h.samples("a").size)
    }

    @Test fun smoothAndTrend() {
        assertEquals(listOf(-60.0, -65.0, -75.0), RssiChart.smooth(listOf(-60, -70, -80), window = 2))
        assertEquals(0, RssiChart.trend(listOf(-60, -70)))
        assertEquals(1, RssiChart.trend(listOf(-80, -80, -80, -80, -70, -70, -70, -70)))
        assertEquals(-1, RssiChart.trend(listOf(-60, -60, -60, -60, -70, -70, -70, -70)))
        assertEquals(0, RssiChart.trend(listOf(-60, -60, -60, -60, -61, -61, -61, -61)))
    }
}
