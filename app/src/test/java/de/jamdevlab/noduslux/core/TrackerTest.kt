package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun ad(type: Int, vararg data: Int) = byteArrayOf((data.size + 1).toByte(), type.toByte()) + ByteArray(data.size) { data[it].toByte() }
private fun mfg(company: Int, vararg d: Int) = ad(0xFF, company and 0xFF, company shr 8, *d)
private fun svc(uuid: Int, vararg d: Int) = ad(0x16, uuid and 0xFF, uuid shr 8, *d)
private val flags = ad(0x01, 0x06)

class TrackerDetectTest {
    // Offline Finding: type 0x12, length 0x19, status, then 22 key bytes, key bits, hint.
    private fun apple(len: Int, status: Int) = mfg(0x004C, 0x12, len, status, *IntArray(len - 1) { 0xAA })

    @Test fun airTagSeparated() {
        val i = TrackerDetect.classify(flags + apple(0x19, 0x10))!!
        assertEquals(TrackerKind.AIRTAG, i.kind); assertEquals(TrackerState.SEPARATED, i.state); assertEquals(SoundProtocol.AIRTAG, i.sound)
        assertTrue(i.canPlaySound)
    }

    @Test fun airTagNearOwnerCannotPlaySound() {
        val i = TrackerDetect.classify(mfg(0x004C, 0x12, 0x02, 0x10, 0x00))!!
        assertEquals(TrackerKind.AIRTAG, i.kind); assertEquals(TrackerState.NEAR_OWNER, i.state)
        assertTrue(!i.canPlaySound)
    }

    @Test fun otherAppleTypes() {
        assertEquals(TrackerKind.FIND_MY_ACCESSORY, TrackerDetect.classify(apple(0x19, 0x25))!!.kind) // bits 5-4 = 10
        assertEquals(TrackerKind.APPLE_DEVICE, TrackerDetect.classify(apple(0x19, 0x04))!!.kind)
        assertNull(TrackerDetect.classify(mfg(0x004C, 0x10, 0x05, 0x01))) // not Offline Finding (Nearby Info)
    }

    @Test fun samsungSmartTag() {
        val sep = TrackerDetect.classify(svc(0xFD5A, 0x12, 1, 2, 3))!! // 0x12 = 0001 0010: offline
        assertEquals(TrackerKind.SAMSUNG, sep.kind); assertEquals(TrackerState.SEPARATED, sep.state); assertNull(sep.sound)
        assertEquals(TrackerState.NEAR_OWNER, TrackerDetect.classify(svc(0xFD5A, 0x15, 1, 2, 3))!!.state) // 101 = connected
        assertNull(TrackerDetect.classify(svc(0xFD5A, 0x40, 1))) // not a SmartTag header
    }

    @Test fun googleFindMyDevice() {
        val sep = TrackerDetect.classify(svc(0xFEAA, 0x41, 1, 2, 3))!!
        assertEquals(TrackerKind.GOOGLE, sep.kind); assertEquals(TrackerState.SEPARATED, sep.state); assertEquals(SoundProtocol.DULT, sep.sound)
        assertEquals(TrackerState.NEAR_OWNER, TrackerDetect.classify(svc(0xFEAA, 0x40, 1, 2, 3))!!.state)
        assertNull(TrackerDetect.classify(svc(0xFEAA, 0x00, 1, 2, 3))) // plain Eddystone-UID
    }

    @Test fun tileChipoloPebblebee() {
        assertEquals(TrackerKind.TILE, TrackerDetect.classify(svc(0xFEED, 2, 0, 9))!!.kind)
        assertEquals(TrackerKind.TILE, TrackerDetect.classify(ad(0x03, 0xEC, 0xFE))!!.kind)
        assertNull(TrackerDetect.classify(svc(0xFEED, 2, 0))!!.sound)
        assertEquals(TrackerKind.CHIPOLO, TrackerDetect.classify(svc(0xFE33, 1, 0))!!.kind)
        assertEquals(SoundProtocol.PEBBLEBEE, TrackerDetect.classify(svc(0xFA25, 1))!!.sound)
    }

    @Test fun dultNearOwnerBit() {
        val sep = TrackerDetect.classify(svc(0xFCB2, 0x07, 0x00, 1, 2))!!
        assertEquals(TrackerKind.DULT, sep.kind); assertEquals(TrackerState.SEPARATED, sep.state); assertEquals(SoundProtocol.DULT, sep.sound)
        assertEquals(TrackerState.NEAR_OWNER, TrackerDetect.classify(svc(0xFCB2, 0x07, 0x01))!!.state)
        assertEquals(TrackerState.SEPARATED, TrackerDetect.classify(svc(0xFCB2, 0x07, 0xFE))!!.state) // only the lowest bit counts
    }

    @Test fun ordinaryAndMalformed() {
        assertNull(TrackerDetect.classify(null))
        assertNull(TrackerDetect.classify(flags + ad(0x09, 'a'.code, 'b'.code)))
        assertNull(TrackerDetect.classify(byteArrayOf(5, 0xFF.toByte(), 0x4C)))
    }

    @Test fun soundOpcodes() {
        assertEquals(listOf<Byte>(0x00, 0x03), SoundProtocol.DULT.start.toList())
        assertEquals(listOf<Byte>(0xAF.toByte()), SoundProtocol.AIRTAG.start.toList())
    }
}

class TrackerSessionTest {
    private val sep = TrackerInfo(TrackerKind.AIRTAG, TrackerState.SEPARATED, SoundProtocol.AIRTAG)
    private val near = TrackerInfo(TrackerKind.AIRTAG, TrackerState.NEAR_OWNER, SoundProtocol.AIRTAG)

    @Test fun suspectByTime() {
        val s = TrackerSession()
        s.see("a", sep, 0, -60, null)
        s.see("a", sep, 9 * 60_000L, -60, null)
        assertTrue(s.suspect(s.all().single()).isEmpty())
        s.see("a", sep, 10 * 60_000L, -60, null)
        assertEquals(setOf(SuspectReason.LONG_TIME), s.suspect(s.all().single()))
        assertEquals(3, s.all().single().count)
    }

    @Test fun suspectByPlace() {
        val s = TrackerSession()
        s.see("a", sep, 0, -60, GeoPoint(52.5200, 13.4050))
        s.see("a", sep, 1_000, -60, GeoPoint(52.5210, 13.4050)) // about 111 m
        assertTrue(s.suspect(s.all().single()).isEmpty())
        s.see("a", sep, 2_000, -60, GeoPoint(52.5250, 13.4050)) // about 556 m
        assertEquals(setOf(SuspectReason.MOVED), s.suspect(s.all().single()))
    }

    @Test fun nearOwnerIsNeverSuspect() {
        val s = TrackerSession()
        s.see("a", near, 0, -60, null); s.see("a", near, 20 * 60_000L, -60, null)
        assertTrue(s.suspect(s.all().single()).isEmpty())
    }

    @Test fun capsEntriesAndSamplesHistory() {
        val s = TrackerSession(maxEntries = 2)
        s.see("a", sep, 0, -60, null); s.see("a", sep, 500, -62, null); s.see("a", sep, 1_500, -64, null)
        assertEquals(2, s.history.samples("a").size) // at most one sample per second
        s.see("b", sep, 2_000, -60, null); s.see("c", sep, 3_000, -60, null)
        assertEquals(listOf("b", "c"), s.all().map { it.address }) // least recently seen dropped
    }

    @Test fun distance() {
        assertEquals(111_195.0, GeoPoint(0.0, 0.0).distanceTo(GeoPoint(1.0, 0.0)), 200.0)
    }
}
