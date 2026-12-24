package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class MqttTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun remainingLengthVarint() {
        assertArrayEquals(bytes(0), Mqtt.encodeLength(0))
        assertArrayEquals(bytes(127), Mqtt.encodeLength(127))
        assertArrayEquals(bytes(0x80, 0x01), Mqtt.encodeLength(128))
        assertArrayEquals(bytes(0xFF, 0x7F), Mqtt.encodeLength(16_383))
        assertArrayEquals(bytes(0x80, 0x80, 0x01), Mqtt.encodeLength(16_384))
        assertArrayEquals(bytes(0xFF, 0xFF, 0xFF, 0x7F), Mqtt.encodeLength(268_435_455))
    }

    @Test fun stringHasLengthPrefix() {
        assertArrayEquals(bytes(0, 4, 'M'.code, 'Q'.code, 'T'.code, 'T'.code), Mqtt.string("MQTT"))
        assertArrayEquals(bytes(0, 2, 0xC3, 0xA4), Mqtt.string("ä"))
    }

    @Test fun connectWithoutCredentials() {
        val p = Mqtt.connect("c1", null, null, 60)
        assertArrayEquals(bytes(0x10, 14, 0, 4, 'M'.code, 'Q'.code, 'T'.code, 'T'.code, 4, 0x02, 0, 60, 0, 2, 'c'.code, '1'.code), p)
    }

    @Test fun connectWithUserAndPasswordSetsFlags() {
        val p = Mqtt.connect("c", "u", "pw", 30)
        assertEquals(0xC2, p[9].toInt() and 0xFF)
        assertEquals(20, p[1].toInt())
    }

    @Test fun subscribeAndPublishBytes() {
        assertArrayEquals(bytes(0x82, 6, 0, 7, 0, 1, '#'.code, 1), Mqtt.subscribe(7, "#"))
        assertArrayEquals(bytes(0x30, 5, 0, 1, 'a'.code, 'x'.code, 'y'.code), Mqtt.publish("a", "xy".toByteArray()))
        // qos 1 + retain = flags 0011
        assertArrayEquals(bytes(0x33, 7, 0, 1, 'a'.code, 0, 9, 'x'.code, 'y'.code), Mqtt.publish("a", "xy".toByteArray(), qos = 1, retain = true, packetId = 9))
        assertArrayEquals(bytes(0x40, 2, 0x01, 0x02), Mqtt.puback(0x0102))
    }

    @Test fun decodesConnAckAndPublish() {
        assertEquals(MqttPacket.ConnAck(5), Mqtt.read(ByteArrayInputStream(bytes(0x20, 2, 0, 5))))
        // QoS 1, retained: topic "t/a", id 258, payload "hi"
        val p = Mqtt.read(ByteArrayInputStream(bytes(0x33, 9, 0, 3, 't'.code, '/'.code, 'a'.code, 1, 2, 'h'.code, 'i'.code))) as MqttPacket.Publish
        assertEquals("t/a", p.topic); assertEquals(1, p.qos); assertTrue(p.retain); assertEquals(258, p.packetId)
        assertEquals("hi", String(p.payload))
    }

    @Test fun decodesQos0PublishWithoutId() {
        val p = Mqtt.read(ByteArrayInputStream(bytes(0x30, 5, 0, 1, 'a'.code, 'x'.code, 'y'.code))) as MqttPacket.Publish
        assertEquals(null, p.packetId); assertFalse(p.retain); assertEquals("xy", String(p.payload))
    }

    @Test fun decodesSubAckPingRespAndLongPayload() {
        assertEquals(MqttPacket.SubAck(7, listOf(1)), Mqtt.read(ByteArrayInputStream(bytes(0x90, 3, 0, 7, 1))))
        assertEquals(MqttPacket.PingResp, Mqtt.read(ByteArrayInputStream(bytes(0xD0, 0))))
        val payload = ByteArray(300) { 'x'.code.toByte() }
        val p = Mqtt.read(ByteArrayInputStream(Mqtt.publish("a", payload))) as MqttPacket.Publish
        assertEquals(300, p.payload.size)
    }

    @Test fun truncatedAndMalformedPackets() {
        assertThrowsIo { Mqtt.read(ByteArrayInputStream(bytes(0x30, 5, 0, 1))) }
        assertThrowsIo { Mqtt.read(ByteArrayInputStream(bytes(0x30, 0xFF, 0xFF, 0xFF, 0xFF, 0x01))) }
        assertThrowsIo { Mqtt.decode(0x30, bytes(0, 9, 'a'.code)) }
    }

    @Test fun displayTextOrHex() {
        assertEquals("héllo" to false, Mqtt.display("héllo".toByteArray()))
        assertEquals("00 FF 10" to true, Mqtt.display(bytes(0, 0xFF, 0x10)))
        assertEquals("" to false, Mqtt.display(ByteArray(0)))
    }

    @Test fun hugePacketIsRefusedBeforeAllocating() =
        assertThrowsIo { Mqtt.read((bytes(0x30) + Mqtt.encodeLength(Mqtt.MAX_PACKET + 1)).inputStream()) }

    private fun assertThrowsIo(block: () -> Unit) {
        try { block(); throw AssertionError("expected IOException") } catch (_: IOException) {}
    }
}
