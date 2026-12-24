package de.jamdevlab.noduslux.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** Packets the client understands; everything else arrives as [Other]. */
sealed interface MqttPacket {
    data class ConnAck(val returnCode: Int) : MqttPacket
    data class Publish(val topic: String, val payload: ByteArray, val qos: Int, val retain: Boolean, val packetId: Int?) : MqttPacket
    data class SubAck(val packetId: Int, val codes: List<Int>) : MqttPacket
    data class PubAck(val packetId: Int) : MqttPacket
    data object PingResp : MqttPacket
    data class Other(val type: Int) : MqttPacket
}

/** MQTT 3.1.1 packet encoding and decoding (no network code). */
object Mqtt {
    private const val CONNECT = 1
    private const val PUBLISH = 3
    private const val PUBACK = 4
    private const val SUBSCRIBE = 8
    private const val DISCONNECT = 14
    const val MAX_PACKET = 8 * 1024 * 1024

    val PINGREQ = byteArrayOf(0xC0.toByte(), 0)
    val DISCONNECT_PACKET = byteArrayOf((DISCONNECT shl 4).toByte(), 0)

    /** Remaining length: 7 bits per byte, high bit = more follows, at most 4 bytes. */
    fun encodeLength(n: Int): ByteArray {
        require(n in 0..268_435_455)
        val out = ByteArrayOutputStream()
        var x = n
        do {
            var b = x % 128
            x /= 128
            if (x > 0) b = b or 0x80
            out.write(b)
        } while (x > 0)
        return out.toByteArray()
    }

    /** UTF-8 string with a 2-byte length prefix. */
    fun string(s: String): ByteArray {
        val b = s.toByteArray(Charsets.UTF_8)
        require(b.size <= 0xFFFF)
        return byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b
    }

    private fun packet(firstByte: Int, body: ByteArray) = byteArrayOf(firstByte.toByte()) + encodeLength(body.size) + body

    private fun u16(id: Int) = byteArrayOf((id shr 8).toByte(), id.toByte())

    fun connect(clientId: String, user: String?, password: String?, keepAliveSec: Int, cleanSession: Boolean = true): ByteArray {
        var flags = if (cleanSession) 0x02 else 0
        if (!user.isNullOrEmpty()) flags = flags or 0x80
        if (!user.isNullOrEmpty() && !password.isNullOrEmpty()) flags = flags or 0x40
        var body = string("MQTT") + byteArrayOf(4, flags.toByte()) + u16(keepAliveSec) + string(clientId)
        if (!user.isNullOrEmpty()) body += string(user)
        if (!user.isNullOrEmpty() && !password.isNullOrEmpty()) body += string(password)
        return packet(CONNECT shl 4, body)
    }

    /** SUBSCRIBE with one filter; the first byte 0x82 is type 8 with the mandatory flags 0010. */
    fun subscribe(packetId: Int, filter: String, qos: Int = 1): ByteArray =
        packet((SUBSCRIBE shl 4) or 0x02, u16(packetId) + string(filter) + byteArrayOf(qos.toByte()))

    fun publish(topic: String, payload: ByteArray, qos: Int = 0, retain: Boolean = false, packetId: Int = 1): ByteArray {
        val flags = (qos shl 1) or (if (retain) 1 else 0)
        val id = if (qos > 0) u16(packetId) else byteArrayOf()
        return packet((PUBLISH shl 4) or flags, string(topic) + id + payload)
    }

    fun puback(packetId: Int): ByteArray = packet(PUBACK shl 4, u16(packetId))

    /** Reads one packet; throws [EOFException] when the stream ends and [IOException] for malformed data. */
    fun read(input: InputStream): MqttPacket {
        val first = input.read()
        if (first < 0) throw EOFException()
        var length = 0
        var shift = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw EOFException()
            length += (b and 0x7F) shl shift
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 21) throw IOException("bad remaining length")
        }
        // A length of up to 256 MB is valid MQTT, but would end the app with an out-of-memory error.
        if (length > MAX_PACKET) throw IOException("packet too large ($length bytes)")
        val body = ByteArray(length)
        var got = 0
        while (got < length) {
            val n = input.read(body, got, length - got)
            if (n < 0) throw EOFException()
            got += n
        }
        return decode(first, body)
    }

    fun decode(first: Int, body: ByteArray): MqttPacket {
        val type = first shr 4
        try {
            return when (type) {
                2 -> MqttPacket.ConnAck(body[1].toInt() and 0xFF)
                PUBLISH -> {
                    val qos = (first shr 1) and 3
                    val topicLen = u16(body, 0)
                    val topic = String(body, 2, topicLen, Charsets.UTF_8)
                    var pos = 2 + topicLen
                    val id = if (qos > 0) u16(body, pos).also { pos += 2 } else null
                    MqttPacket.Publish(topic, body.copyOfRange(pos, body.size), qos, first and 1 != 0, id)
                }
                PUBACK -> MqttPacket.PubAck(u16(body, 0))
                9 -> MqttPacket.SubAck(u16(body, 0), body.drop(2).map { it.toInt() and 0xFF })
                13 -> MqttPacket.PingResp
                else -> MqttPacket.Other(type)
            }
        } catch (e: IndexOutOfBoundsException) {
            throw IOException("malformed packet")
        }
    }

    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    /** Text if the payload is valid UTF-8 without control characters, else spaced hex. Second = true for hex. */
    fun display(payload: ByteArray): Pair<String, Boolean> {
        val text = runCatching {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(payload)).toString()
        }.getOrNull()
        return if (text != null && text.none { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) text to false
        else payload.joinToString(" ") { "%02X".format(it) } to true
    }

    /** CONNACK return codes 1..5 of MQTT 3.1.1. */
    val REFUSED = mapOf(1 to "protocol version", 2 to "client id", 3 to "server unavailable", 4 to "bad user or password", 5 to "not authorized")
}
