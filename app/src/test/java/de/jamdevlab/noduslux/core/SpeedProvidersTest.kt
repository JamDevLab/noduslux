package de.jamdevlab.noduslux.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedProvidersTest {
    @Test fun cloudflareUrls() {
        val p = SpeedProviders.byId("cloudflare")
        assertEquals("https://speed.cloudflare.com/__down?bytes=100000", p.downloadUrl(100_000))
        assertEquals("https://speed.cloudflare.com/__up", p.uploadUrl())
        assertEquals("https://speed.cloudflare.com/__down?bytes=0", p.latencyUrl())
        assertEquals("speed.cloudflare.com", p.host)
    }

    @Test fun librespeedChunksRoundUpToMib() {
        val p = SpeedProviders.byId("ls_clouvider_fra")
        assertEquals("https://fra.speedtest.clouvider.net/backend/garbage.php?ckSize=1", p.downloadUrl(100_000))
        assertEquals("https://fra.speedtest.clouvider.net/backend/garbage.php?ckSize=2", p.downloadUrl(1_048_577))
        assertEquals("https://fra.speedtest.clouvider.net/backend/garbage.php?ckSize=24", p.downloadUrl(25_000_000))
        assertEquals("https://fra.speedtest.clouvider.net/backend/empty.php", p.uploadUrl())
        assertEquals("GET", p.latencyMethod)
    }

    @Test fun fileProvidersAreDownloadOnly() {
        val p = SpeedProviders.byId("file_ovh")
        assertFalse(p.hasUpload)
        assertNull(p.uploadUrl())
        assertEquals("https://proof.ovh.net/files/100Mb.dat", p.downloadUrl(5))
        assertEquals("HEAD", p.latencyMethod)
    }

    @Test fun unknownIdFallsBackAndIdsAreUnique() {
        assertEquals(SpeedProviders.DEFAULT, SpeedProviders.byId("gone"))
        assertEquals(SpeedProviders.ALL.size, SpeedProviders.ALL.map { it.id }.toSet().size)
        assertTrue(SpeedProviders.ALL.all { it.base.startsWith("https://") })
    }
}
