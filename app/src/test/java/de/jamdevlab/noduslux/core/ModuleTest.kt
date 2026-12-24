package de.jamdevlab.noduslux.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Robolectric only for the real org.json (the plain unit-test android.jar has stubs that throw).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModuleProtocolTest {
    @Test
    fun requestIsOneLine() {
        val line = ModuleProtocol.request(3, "survey", mapOf("dwell" to 200, "channels" to listOf(1, 6, 11), "skip" to null))
        assertTrue(line.endsWith("\n"))
        val o = JSONObject(line)
        assertEquals(3, o.getInt("id"))
        assertEquals("survey", o.getString("cmd"))
        assertEquals(6, o.getJSONArray("channels").getInt(1))
        assertTrue(!o.has("skip"))
    }

    @Test
    fun parsesRepliesEventsAndIgnoresBootLog() {
        assertNull(ModuleProtocol.parse("ets Jun  8 2016 00:22:57"))
        assertNull(ModuleProtocol.parse("{broken"))
        val reply = ModuleProtocol.parse("""{"id":1,"ok":true,"name":"NodusLux","board":"esp32","fw":"0.1.0","proto":1,"mac":"24:6f:28:aa:bb:cc","caps":["scan","survey","ap"]}""")
        reply as ModuleMessage.Reply
        assertEquals(1, reply.id)
        assertTrue(reply.ok)
        val info = ModuleProtocol.info(reply.body)
        assertEquals(ModuleInfo("NodusLux", "esp32", "0.1.0", 1, "24:6f:28:aa:bb:cc", listOf("scan", "survey", "ap")), info)
        assertEquals("004711", ModuleProtocol.info(JSONObject("""{"fw":"0.4.0","pin":"004711"}""")).pin)
        val err = ModuleProtocol.parse("""{"id":4,"ok":false,"error":"busy"}""") as ModuleMessage.Reply
        assertEquals("busy", err.error)
        val ev = ModuleProtocol.parse("""{"ev":"survey","ch":6,"frames":412,"busy":137,"deauth":2}""") as ModuleMessage.Event
        assertEquals(SurveyChannel(6, 412, 100, 2), ModuleProtocol.survey(ev.body))
        val clients = ModuleProtocol.clients(JSONObject("""{"clients":[{"mac":"aa:bb:cc:dd:ee:01","ip":"","rssi":-41}]}"""))
        assertEquals(listOf(ApClient("aa:bb:cc:dd:ee:01", null, -41)), clients)
    }

    @Test
    fun versionsDecideUpdates() {
        assertTrue(ModuleProtocol.compareVersions("0.10.0", "0.9.1") > 0)
        assertEquals(0, ModuleProtocol.compareVersions("1.0", "1.0.0"))
        val info = ModuleInfo("NodusLux", "esp32", "0.0.9", 1, "", emptyList())
        assertEquals(ModuleState.UPDATE_AVAILABLE, ModuleProtocol.state(info, "0.1.0"))
        assertEquals(ModuleState.OK, ModuleProtocol.state(info.copy(firmware = "0.1.0"), "0.1.0"))
        assertEquals(ModuleState.OK, ModuleProtocol.state(info, null))
        assertEquals(ModuleState.APP_TOO_OLD, ModuleProtocol.state(info.copy(proto = ModuleProtocol.VERSION + 1), "0.1.0"))
    }

    @Test
    fun linesSurviveChunking() {
        val line = ModuleProtocol.request(7, "ap_start", mapOf("ssid" to "Test-ÄP", "pass" to "testtest"))
        val asm = LineAssembler()
        val got = ModuleProtocol.chunks("boot noise\r\n$line", 20).flatMap { asm.feed(it) }
        assertEquals(listOf("boot noise", line.trimEnd()), got)
        // An overlong line is dropped, the next one survives.
        val small = LineAssembler(max = 8)
        assertEquals(listOf("ok"), small.feed("0123456789\nok\n".encodeToByteArray()))
    }

    @Test
    fun ch34xBaudMatchesLinuxDriver() {
        assertEquals(0xCC83 to 0x08, ModuleProtocol.ch34xBaud(115200))
        assertEquals(0xB282 to 0x0C, ModuleProtocol.ch34xBaud(9600))
    }
}
