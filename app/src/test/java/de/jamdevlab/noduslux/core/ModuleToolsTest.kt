package de.jamdevlab.noduslux.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModuleToolsTest {
    @Test fun parsesJoinAndDhcp() {
        val j = ModuleTools.join(JSONObject("""{"id":1,"ok":true,"ssid":"Heim","ip":"192.168.1.40","mask":"255.255.255.0","gw":"192.168.1.1","dns":"192.168.1.1","bssid":"aa:bb:cc:dd:ee:ff","ch":6,"rssi":-50}"""))
        assertEquals("192.168.1.40", j.ip)
        assertEquals(6, j.channel)
        val d = ModuleTools.dhcp(JSONObject("""{"ev":"dhcp","server":"192.168.1.1","offer":"192.168.1.77","mask":"255.255.255.0","router":"192.168.1.1","dns":"1.1.1.1","lease":86400}"""))
        assertEquals(86400L, d.leaseSeconds)
        assertEquals("192.168.1.77", d.offer)
    }

    @Test fun twoDhcpServersArePoor() {
        val a = DhcpOffer("192.168.1.1", "", "", "", "", 0)
        assertEquals(Quality.FAIR, ModuleTools.dhcpQuality(emptyList()))
        assertEquals(Quality.GOOD, ModuleTools.dhcpQuality(listOf(a, a)))
        assertEquals(Quality.POOR, ModuleTools.dhcpQuality(listOf(a, a.copy(server = "192.168.1.99"))))
    }

    @Test fun frameDecodesBase64AndRejectsGarbage() {
        val f = ModuleTools.frame(JSONObject("""{"ev":"pkt","t":5,"len":300,"rssi":-40,"d":"gAAA"}"""))!!
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0, 0), f.data)
        assertEquals(300, f.length)
        assertNull(ModuleTools.frame(JSONObject("""{"ev":"pkt","d":"%%%"}""")))
    }

    @Test fun pcapHeaderAndRecordsSurviveClockWrap() {
        val frames = listOf(
            CapturedFrame(0xFFFF_FF00L, 10, -40, byteArrayOf(1, 2)),
            CapturedFrame(0x100L, 3, -41, byteArrayOf(3, 4, 5)), // the module clock wrapped: 0x200 µs later
        )
        val b = ByteBuffer.wrap(ModuleTools.pcap(frames, startMs = 1_000)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xa1b2c3d4.toInt(), b.getInt(0))
        assertEquals(105, b.getInt(20))
        // record 1 at 24: ts 1 s 0 µs, incl 2, orig 10
        assertEquals(1, b.getInt(24)); assertEquals(0, b.getInt(28)); assertEquals(2, b.getInt(32)); assertEquals(10, b.getInt(36))
        // record 2 at 24 + 16 + 2: 0x200 µs later, orig never below incl
        assertEquals(1, b.getInt(42)); assertEquals(0x200, b.getInt(46)); assertEquals(3, b.getInt(50)); assertEquals(3, b.getInt(54))
        assertEquals(24 + 16 + 2 + 16 + 3, b.limit())
    }

    @Test fun otaChunksJoinBackToTheImage() {
        val image = ByteArray(2000) { it.toByte() }
        val chunks = ModuleTools.otaChunks(image, 720)
        assertEquals(3, chunks.size)
        assertArrayEquals(image, chunks.map { Base64.getDecoder().decode(it) }.reduce { a, b -> a + b })
        // a full chunk in its request stays below the 1024-byte line limit of the firmware
        assertTrue(ModuleProtocol.request(99999, "ota_data", mapOf("seq" to 9999, "d" to chunks[0])).length < 1024)
    }

    @Test fun macCheck() {
        assertTrue(ModuleTools.isMac("aa:bb:cc:dd:ee:ff"))
        assertTrue(ModuleTools.isMac("AA-BB-CC-DD-EE-FF"))
        assertFalse(ModuleTools.isMac("aa:bb:cc:dd:ee"))
    }

    @Test fun wlogStatsAndCsv() {
        val samples = listOf(WlogSample(0, -50, 6, 23), WlogSample(1, -60, 6, -1), WlogSample(2, 0, 0, -1), WlogSample(3, -55, 6, 41))
        val st = ModuleTools.wlogStats(samples)
        assertEquals(2.3, st.rttMin!!, 0.001); assertEquals(3.2, st.rttAvg!!, 0.001); assertEquals(4.1, st.rttMax!!, 0.001)
        assertEquals(-55, st.rssiAvg); assertEquals(50.0, st.lossPercent, 0.001)
        assertEquals(0.0, ModuleTools.wlogStats(emptyList()).lossPercent, 0.0)
        assertNull(ModuleTools.wlogStats(listOf(WlogSample(0, -50, 6, -1))).rttAvg)
        assertEquals("second,rssi_dbm,channel,rtt_ms\n0,-50,6,2.3\n2,-60,6,\n4,,0,\n6,-55,6,4.1\n", ModuleTools.wlogCsv(samples, 2))
        assertEquals(WlogSample(7, -57, 6, 23), ModuleTools.wlogSample(JSONObject("""{"ev":"wlog","n":7,"rssi":-57,"ch":6,"rtt":23}""")))
    }

    @Test fun radiotapPcapKeepsRateAndChannel() {
        val b = ByteBuffer.wrap(ModuleTools.pcap(listOf(CapturedFrame(0, 24, -40, ByteArray(24), channel = 6, rate = 12)), 0)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(127, b.getInt(20))
        assertEquals(15 + 24, b.getInt(32))
        assertEquals(12, b.get(24 + 16 + 9).toInt()); assertEquals(2437, b.getShort(24 + 16 + 10).toInt()); assertEquals(-40, b.get(24 + 16 + 14).toInt())
    }

    @Test fun advertisementsBecomeDevicesAndPcap() {
        val r = ModuleTools.adv(JSONObject("""{"ev":"adv","t":5,"a":"aa:bb:cc:dd:ee:01","at":1,"et":0,"rssi":-60,"d":"02010606094e6f647573"}"""))!!
        val d = ModuleTools.advDevices(listOf(r)).single()
        assertEquals("aa:bb:cc:dd:ee:01", d.address); assertEquals("Nodus", d.name); assertTrue(d.connectable)
        val b = ByteBuffer.wrap(ModuleTools.blePcap(listOf(r), 0)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(256, b.getInt(20))
        val body = 24 + 16
        assertEquals(10 + 4 + 2 + 6 + r.data.size + 3, b.getInt(32))
        assertEquals(0x40, b.get(body + 14).toInt()) // random address, ADV_IND
        assertEquals(0x01, b.get(body + 16).toInt()) // address, little endian
    }

    @Test fun flashOffsetFollowsTheImageType() {
        val app = ByteArray(100).also { it[0] = 0xE9.toByte(); it[32] = 0x32; it[33] = 0x54; it[34] = 0xCD.toByte(); it[35] = 0xAB.toByte() }
        assertEquals(0x10000, ModuleTools.guessFlashOffset(app))
        assertEquals(0x1000, ModuleTools.guessFlashOffset(ByteArray(100).also { it[0] = 0xE9.toByte() }))
        assertEquals(0, ModuleTools.guessFlashOffset(ByteArray(0x20000) { 0xFF.toByte() }.also { it[0x1000] = 0xE9.toByte() }))
        assertNull(ModuleTools.guessFlashOffset(ByteArray(10)))
    }
}
