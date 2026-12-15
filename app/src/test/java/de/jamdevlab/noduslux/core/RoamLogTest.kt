package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoamLogTest {
    private fun s(t: Int, b: String?, rssi: Int? = -60) = RoamSample(t * 1000L, b, if (b == null) null else rssi)

    @Test fun seamlessChangeHasNoGap() {
        val l = RoamLog()
        l.add(s(0, "A", -78)); l.add(s(1, "A", -80)); l.add(s(2, "B", -52))
        assertEquals(listOf(RoamEvent(2000, "A", "B", -80, -52, 0)), l.events)
    }

    @Test fun disconnectGapIsMeasuredFromLastConnectedSample() {
        val l = RoamLog()
        l.add(s(0, "A", -85)); l.add(s(1, null)); l.add(s(2, null)); l.add(s(3, "B", -55))
        assertEquals(3000L, l.events.single().gapMs)
        assertEquals(-85, l.events.single().rssiBefore)
    }

    @Test fun reconnectToSameApIsNoEventAndStartIsNoEvent() {
        val l = RoamLog()
        l.add(s(0, null)); l.add(s(1, "A")); l.add(s(2, null)); l.add(s(3, "A")); l.add(s(4, "A"))
        assertTrue(l.events.isEmpty())
        assertEquals(listOf("A"), l.bssids())
    }

    @Test fun keepsOnlyTheNewestSamples() {
        val l = RoamLog(maxSamples = 3)
        (0..4).forEach { l.add(s(it, "A")) }
        assertEquals(listOf(2000L, 3000L, 4000L), l.samples.map { it.timeMs })
    }

    @Test fun namesComeFromScan() {
        val n = WifiNet("Heimnetz", "aa:bb:cc:dd:ee:01", -50, 5180, 5180, 20, Security.WPA2)
        assertEquals("Heimnetz 5 GHz", RoamNames.name("AA:BB:CC:DD:EE:01", listOf(n)))
        assertEquals(null, RoamNames.name("x", listOf(n)))
        assertEquals("ee:01", RoamNames.tail("aa:bb:cc:dd:ee:01"))
    }
}
