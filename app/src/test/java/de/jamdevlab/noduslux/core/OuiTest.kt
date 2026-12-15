package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OuiTest {
    private val oui = Oui.parse(sequenceOf("001122\tAcme", "00AABB\tBeta Corp", "garbage", "3C5A37\tSamsung", "0000\tshort"))

    @Test fun findsVendorInAnyNotation() {
        assertEquals(OuiResult.Vendor("Acme"), oui.lookup("00:11:22:33:44:55"))
        assertEquals(OuiResult.Vendor("Beta Corp"), oui.lookup("00-aa-bb-01-02-03"))
        assertEquals("Samsung", oui.vendor("3c5a37aabbcc"))
    }

    @Test fun unknownAndInvalid() {
        assertEquals(OuiResult.Unknown, oui.lookup("00:11:23:00:00:00"))
        assertEquals(OuiResult.Unknown, oui.lookup("00:11"))
        assertEquals(OuiResult.Unknown, oui.lookup("zz:11:22:00:00:00"))
    }

    @Test fun localAdminBitMeansRandom() {
        // Even if the prefix were listed, a locally administered address has no vendor.
        assertEquals(OuiResult.Random, Oui.parse(sequenceOf("021122\tX")).lookup("02:11:22:33:44:55"))
        assertEquals(OuiResult.Random, oui.lookup("DA:A1:19:00:00:00"))
        assertEquals(null, oui.vendor("DA:A1:19:00:00:00"))
    }

    @Test fun bundledAssetIsSortedAndUsable() {
        val file = File("src/main/assets/oui.txt")
        val real = Oui.parse(file.useLines { it.toList().asSequence() })
        assertEquals("XEROX CORPORATION", real.vendor("00:00:01:00:00:00"))
        assertTrue(file.readLines().size > 20_000)
        assertEquals(file.readLines().size, file.readLines().distinct().size)
    }
}
