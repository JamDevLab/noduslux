package de.jamdevlab.noduslux.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.jamdevlab.noduslux.core.KnownDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class ProfileStoreTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun oldFileWithoutNoteStillLoads() {
        File(app.filesDir, "profiles.json").writeText(
            """{"net":{"devices":[{"ip":"192.168.1.5","name":"nas","userName":"NAS","kind":"nas","kindOverride":"printer","firstSeen":1,"lastSeen":2,"ports":[22,80]}]}}""",
        )
        val d = ProfileStore(app).devices("net").single()
        assertNull(d.note)
        assertEquals("NAS", d.userName); assertEquals("printer", d.kindOverride); assertEquals(listOf(22, 80), d.openPorts)
    }

    @Test fun noteRoundTripsAndIsOmittedWhenEmpty() {
        val store = ProfileStore(app)
        store.save("n", listOf(KnownDevice("10.0.0.2", null, 1, 2, note = "Keller\nzweite Zeile"), KnownDevice("10.0.0.3", null, 1, 2)))
        val back = store.devices("n")
        assertEquals("Keller\nzweite Zeile", back[0].note)
        assertNull(back[1].note)
        assertFalse(File(app.filesDir, "profiles.json").readText().split("\"ip\":\"10.0.0.3\"")[1].substringBefore("}").contains("note"))
    }
}
