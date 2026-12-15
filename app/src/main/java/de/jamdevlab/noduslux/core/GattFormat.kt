package de.jamdevlab.noduslux.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** GATT characteristic properties (bit values from the Bluetooth core spec). */
enum class GattProp(val mask: Int) { READ(0x02), WRITE_NO_RESPONSE(0x04), WRITE(0x08), NOTIFY(0x10), INDICATE(0x20) }

object GattFormat {
    fun props(flags: Int): List<GattProp> = GattProp.entries.filter { flags and it.mask != 0 }

    fun hex(b: ByteArray): String = b.joinToString(" ") { "%02X".format(it) }

    /** "0A ff 1", "0x0Aff" and "0aff" are all accepted when they make whole bytes; anything else is null. */
    fun fromHex(s: String): ByteArray? {
        val t = s.trim().removePrefix("0x").filter { !it.isWhitespace() }
        if (t.isEmpty() || t.length % 2 != 0 || !t.all { it in "0123456789abcdefABCDEF" }) return null
        return ByteArray(t.length / 2) { t.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** The bytes as UTF-8 text, or null when they are not valid, printable text of at least 2 characters (a single byte is mostly a number). Trailing zeros are dropped. */
    fun text(b: ByteArray): String? {
        val trimmed = b.dropLastWhile { it == 0.toByte() }.toByteArray()
        if (trimmed.size < 2) return null
        val s = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(trimmed)).toString()
        } catch (_: CharacterCodingException) { return null }
        return s.takeIf { t -> t.none { it.isISOControl() && it != '\n' && it != '\t' } }
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
    private fun s16(b: ByteArray, i: Int) = u16(b, i).toShort().toInt()

    /** A readable value for well-known characteristics (number is the 16-bit UUID), null when unknown or too short. */
    fun decode(short: Int?, b: ByteArray): String? = when (short) {
        0x2A19 -> if (b.isNotEmpty()) "${u8(b, 0)} %" else null
        0x2A00, 0x2A24, 0x2A25, 0x2A26, 0x2A27, 0x2A28, 0x2A29 -> text(b)
        0x2A01 -> if (b.size >= 2) BleNames.appearance(u16(b, 0)) else null
        0x2A07 -> if (b.isNotEmpty()) "${b[0].toInt()} dBm" else null
        0x2A6E -> if (b.size >= 2) "%.2f °C".format(java.util.Locale.ROOT, s16(b, 0) / 100.0) else null
        0x2A6F -> if (b.size >= 2) "%.2f %%".format(java.util.Locale.ROOT, u16(b, 0) / 100.0) else null
        0x2A6D -> if (b.size >= 4) "%.1f hPa".format(java.util.Locale.ROOT, ((u16(b, 0) or (u16(b, 2) shl 16)).toLong() and 0xFFFFFFFFL) / 1000.0) else null
        0x2A37 -> when {
            b.isEmpty() -> null
            b[0].toInt() and 1 == 0 && b.size >= 2 -> "${u8(b, 1)} bpm"
            b[0].toInt() and 1 == 1 && b.size >= 3 -> "${u16(b, 1)} bpm"
            else -> null
        }
        else -> null
    }
}
