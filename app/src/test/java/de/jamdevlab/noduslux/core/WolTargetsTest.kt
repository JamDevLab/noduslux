package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Robolectric only for the real org.json.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WolTargetsTest {
    private val a = WolTarget("NAS", "AA:BB:CC:DD:EE:FF", "192.0.2.255", 7)
    private val b = WolTarget("PC", "11:22:33:44:55:66")

    @Test fun roundTrip() = assertEquals(listOf(a, b), WolTargets.decode(WolTargets.encode(listOf(a, b))))

    @Test fun decodeSkipsBadEntriesAndText() {
        assertEquals(emptyList<WolTarget>(), WolTargets.decode(null))
        assertEquals(emptyList<WolTarget>(), WolTargets.decode("not json"))
        val t = WolTargets.decode("""[{"name":"x","mac":"zz"},{"mac":"aa-bb-cc-dd-ee-ff","broadcast":"bad","port":99999}]""")
        assertEquals(listOf(WolTarget("AA:BB:CC:DD:EE:FF", "AA:BB:CC:DD:EE:FF")), t)
    }

    @Test fun keyNormalizes() {
        assertEquals("AA:BB:CC:DD:EE:FF", WolTargets.key("aa-bb-cc-dd-ee-ff"))
        assertNull(WolTargets.key("nope"))
    }

    @Test fun upsertAddsReplacesAndRenames() {
        assertEquals(listOf(a, b), WolTargets.upsert(listOf(a), b))
        val renamed = a.copy(name = "NAS 2")
        assertEquals(listOf(renamed, b), WolTargets.upsert(listOf(a, b), renamed))
        // Editing the MAC of an entry replaces it in place.
        val moved = a.copy(mac = "01:02:03:04:05:06")
        assertEquals(listOf(moved, b), WolTargets.upsert(listOf(a, b), moved, replacing = a.mac))
    }

    @Test fun removeAndLimit() {
        assertEquals(listOf(b), WolTargets.remove(listOf(a, b), a.mac))
        val many = (1..WolTargets.MAX).map { WolTarget("n$it", "00:00:00:00:%02X:%02X".format(it / 256, it % 256)) }
        assertEquals(WolTargets.MAX, WolTargets.upsert(many, b).size)
    }
}
