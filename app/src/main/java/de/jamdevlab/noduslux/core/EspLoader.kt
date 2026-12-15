package de.jamdevlab.noduslux.core

import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** SLIP framing of the ESP32 ROM bootloader: 0xC0 ends a frame, 0xDB escapes 0xC0 and 0xDB. */
object Slip {
    fun encode(packet: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(packet.size + 8)
        out.write(0xC0)
        for (b in packet) when (b.toInt() and 0xFF) {
            0xC0 -> { out.write(0xDB); out.write(0xDC) }
            0xDB -> { out.write(0xDB); out.write(0xDD) }
            else -> out.write(b.toInt())
        }
        out.write(0xC0)
        return out.toByteArray()
    }

    /** Bytes outside a frame (the ROM's boot text) are skipped. */
    class Decoder {
        private val buf = ByteArrayOutputStream()
        private var inFrame = false
        private var escape = false

        fun feed(bytes: ByteArray, count: Int = bytes.size): List<ByteArray> {
            val frames = mutableListOf<ByteArray>()
            for (i in 0 until count) {
                val b = bytes[i].toInt() and 0xFF
                when {
                    b == 0xC0 && inFrame && buf.size() > 0 -> { frames += buf.toByteArray(); buf.reset(); inFrame = false }
                    b == 0xC0 -> { inFrame = true; buf.reset() }
                    !inFrame -> Unit
                    escape -> { buf.write(if (b == 0xDC) 0xC0 else if (b == 0xDD) 0xDB else b); escape = false }
                    b == 0xDB -> escape = true
                    else -> buf.write(b)
                }
            }
            return frames
        }
    }
}

/** One image to write and where (from the firmware build's flasher_args.json). */
class FlashImage(val offset: Int, val bytes: ByteArray)

/** The firmware shipped in the app: version and files, from assets/firmware/flash.json. */
data class FirmwareBundle(val version: String, val files: List<Pair<Int, String>>) {
    companion object {
        fun parse(json: String): FirmwareBundle {
            val o = JSONObject(json)
            val files = o.getJSONArray("files")
            return FirmwareBundle(o.getString("version"), List(files.length()) { i ->
                files.getJSONObject(i).let { f -> f.getString("offset").removePrefix("0x").toInt(16) to f.getString("file") }
            })
        }
    }
}

/**
 * Commands of the ESP32 ROM bootloader as esptool sends them (without the flasher stub).
 * Packet: 0x00, command, data length (LE16), checksum (LE32), data. Reply: 0x01, command, length, value (LE32), data + status.
 */
object EspLoader {
    const val FLASH_BEGIN = 0x02
    const val FLASH_DATA = 0x03
    const val SYNC = 0x08
    const val SPI_SET_PARAMS = 0x0B
    const val SPI_ATTACH = 0x0D
    const val CHANGE_BAUDRATE = 0x0F
    const val SPI_FLASH_MD5 = 0x13

    /** Write block size of the ROM loader. */
    const val BLOCK = 0x400
    const val FLASH_SIZE = 4 * 1024 * 1024

    class Reply(val op: Int, val value: Long, val data: ByteArray)

    fun le32(vararg values: Int): ByteArray = ByteArray(values.size * 4) { i -> (values[i / 4] ushr (8 * (i % 4))).toByte() }

    fun packet(op: Int, data: ByteArray = ByteArray(0), checksum: Int = 0): ByteArray =
        byteArrayOf(0, op.toByte(), data.size.toByte(), (data.size shr 8).toByte()) + le32(checksum) + data

    fun checksum(data: ByteArray): Int = data.fold(0xEF) { acc, b -> acc xor (b.toInt() and 0xFF) }

    fun reply(frame: ByteArray): Reply? {
        if (frame.size < 8 || frame[0].toInt() != 1) return null
        val value = (0 until 4).fold(0L) { acc, i -> acc or ((frame[4 + i].toLong() and 0xFF) shl (8 * i)) }
        return Reply(frame[1].toInt() and 0xFF, value, frame.copyOfRange(8, frame.size))
    }

    /** The two status bytes follow [dataLength] bytes of reply data; the first is 0 on success, the second the reason. */
    fun failure(r: Reply, dataLength: Int = 0): Int? = when {
        r.data.size < dataLength + 2 -> -1
        r.data[dataLength].toInt() != 0 -> r.data[dataLength + 1].toInt() and 0xFF
        else -> null
    }

    val syncData: ByteArray = byteArrayOf(0x07, 0x07, 0x12, 0x20) + ByteArray(32) { 0x55 }

    /** ESP32 ROM: SPI attach takes four more bytes ("is legacy" and reserved). */
    val spiAttach: ByteArray = le32(0, 0)

    val spiParams: ByteArray = le32(0, FLASH_SIZE, 64 * 1024, 4 * 1024, 256, 0xFFFF)

    /** The ROM wants the old rate as 0. */
    fun changeBaud(baud: Int) = le32(baud, 0)

    fun blocks(image: ByteArray): List<ByteArray> =
        (image.indices step BLOCK).map { start -> ByteArray(BLOCK) { 0xFF.toByte() }.also { image.copyInto(it, 0, start, minOf(start + BLOCK, image.size)) } }

    /** ESP32 ROM erases exactly [size] bytes (no ESP8266 erase-size quirk). */
    fun flashBegin(size: Int, offset: Int) = le32(size, (size + BLOCK - 1) / BLOCK, BLOCK, offset)

    fun flashData(block: ByteArray, seq: Int) = le32(block.size, seq, 0, 0) + block

    fun md5Request(offset: Int, size: Int) = le32(offset, size, 0, 0)

    /** The ROM answers the MD5 as 32 hex characters before the status bytes. */
    fun md5Of(r: Reply): String = r.data.copyOfRange(0, minOf(32, r.data.size)).decodeToString().lowercase()

    /** Erasing takes about 30 s per MB in the ROM loader (esptool's value), never less than 3 s. */
    fun eraseTimeoutMs(size: Int): Long = maxOf(3_000L, 30_000L * size / (1024 * 1024) + 1_000)
}
