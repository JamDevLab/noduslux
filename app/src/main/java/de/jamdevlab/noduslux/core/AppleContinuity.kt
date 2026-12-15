package de.jamdevlab.noduslux.core

/** What an Apple advertisement says about the device; [model] is a brand name (not translated), else show [kind]. */
enum class AppleKind { AUDIO, WATCH, FIND_MY, NEARBY, ACTION, HANDOFF, AIRPLAY, AIRDROP }

class AppleInfo(val kind: AppleKind, val model: String?)

/** Decodes the Continuity TLVs (type, length, value) in Apple manufacturer data (company 0x004C). */
object AppleContinuity {
    // Proximity Pairing model IDs, big-endian after the prefix byte. Entries marked "?" are from memory of community lists, unverified.
    private val MODELS = mapOf(
        0x0220 to "AirPods", 0x0F20 to "AirPods 2", 0x1320 to "AirPods 3", 0x0E20 to "AirPods Pro", 0x1420 to "AirPods Pro 2",
        0x2420 to "AirPods Pro 2", /* ? USB-C */ 0x0A20 to "AirPods Max", 0x0B20 to "Powerbeats Pro", 0x0520 to "BeatsX",
        0x0320 to "Powerbeats3", 0x0620 to "Beats Solo3", 0x0920 to "Beats Studio3", 0x0D20 to "Powerbeats4", /* ? */
        0x1020 to "Beats Flex", /* ? */ 0x1120 to "Beats Studio Buds", /* ? */ 0x1220 to "Beats Fit Pro", /* ? */
        0x1620 to "Beats Studio Buds+", /* ? */
    )

    // Highest priority first: the first type found decides the label.
    private val TYPES = listOf(
        0x07 to AppleKind.AUDIO, 0x0B to AppleKind.WATCH, 0x12 to AppleKind.FIND_MY, 0x10 to AppleKind.NEARBY,
        0x0F to AppleKind.ACTION, 0x0C to AppleKind.HANDOFF, 0x09 to AppleKind.AIRPLAY, 0x05 to AppleKind.AIRDROP,
    )

    /** [data] is the manufacturer data without the company ID. Null if no known TLV is present. */
    fun decode(data: ByteArray): AppleInfo? {
        val tlvs = mutableMapOf<Int, ByteArray>()
        var i = 0
        while (i + 2 <= data.size) {
            val type = data[i].toInt() and 0xFF
            val len = data[i + 1].toInt() and 0xFF
            if (i + 2 + len > data.size) break
            tlvs.putIfAbsent(type, data.copyOfRange(i + 2, i + 2 + len))
            i += 2 + len
        }
        val (type, kind) = TYPES.firstOrNull { it.first in tlvs } ?: return null
        val v = tlvs.getValue(type)
        val model = if (kind == AppleKind.AUDIO && v.size >= 3) MODELS[((v[1].toInt() and 0xFF) shl 8) or (v[2].toInt() and 0xFF)] else null
        return AppleInfo(kind, model)
    }

    /** From a raw advertisement; null when it has no Apple manufacturer data. */
    fun fromRaw(raw: ByteArray?): AppleInfo? = raw?.let { r ->
        Ble.adStructures(r).filter { it.first == 0xFF && it.second.size >= 3 && it.second[0] == 0x4C.toByte() && it.second[1] == 0.toByte() }
            .firstNotNullOfOrNull { decode(it.second.copyOfRange(2, it.second.size)) }
    }
}
