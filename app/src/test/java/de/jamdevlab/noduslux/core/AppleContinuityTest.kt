package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

class AppleContinuityTest {
    @Test fun airPodsProModel() {
        val i = AppleContinuity.decode(b(0x07, 0x05, 0x01, 0x0E, 0x20, 0x55, 0x00))!!
        assertEquals(AppleKind.AUDIO, i.kind); assertEquals("AirPods Pro", i.model)
    }

    @Test fun unknownAudioModelHasNoName() {
        val i = AppleContinuity.decode(b(0x07, 0x03, 0x01, 0x99, 0x20))!!
        assertEquals(AppleKind.AUDIO, i.kind); assertNull(i.model)
    }

    @Test fun nearbyInfoAndHandoffPicksNearby() {
        assertEquals(AppleKind.NEARBY, AppleContinuity.decode(b(0x10, 0x02, 0x01, 0x1C, 0x0C, 0x01, 0xFF))!!.kind)
    }

    @Test fun watchBeatsNearby() {
        assertEquals(AppleKind.WATCH, AppleContinuity.decode(b(0x10, 0x01, 0x01, 0x0B, 0x01, 0x00))!!.kind)
    }

    @Test fun truncatedAndUnknownGiveNull() {
        assertNull(AppleContinuity.decode(b(0x07, 0x09, 0x01)))
        assertNull(AppleContinuity.decode(b(0x02, 0x15, 0x00)))
    }

    @Test fun fromRawReadsOnlyApple() {
        val apple = b(0x08, 0xFF, 0x4C, 0x00, 0x09, 0x03, 0x00, 0x00, 0x00)
        assertEquals(AppleKind.AIRPLAY, AppleContinuity.fromRaw(apple)!!.kind)
        assertNull(AppleContinuity.fromRaw(b(0x08, 0xFF, 0x75, 0x00, 0x09, 0x03, 0x00, 0x00, 0x00)))
    }
}
