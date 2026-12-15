package de.jamdevlab.noduslux.core

/** Payload builders for the beacon test sender. They return null for input the format cannot carry. */
object BeaconFrames {
    const val APPLE_COMPANY_ID = 0x004C

    /** Eddystone service UUID 0xFEAA; frames travel as its service data. */
    const val EDDYSTONE_UUID = "0000feaa-0000-1000-8000-00805f9b34fb"

    /** Eddystone TX power is calibrated at 0 m, the UI asks for 1 m; free space loses about 41 dB in between. */
    private const val ZERO_TO_ONE_METER_DB = 41

    private val schemes = listOf("http://www.", "https://www.", "http://", "https://")

    /** Slash variants first: they are longer, so the first match is the shortest encoding. */
    private val expansions = listOf(
        ".com/", ".org/", ".edu/", ".net/", ".info/", ".biz/", ".gov/",
        ".com", ".org", ".edu", ".net", ".info", ".biz", ".gov",
    )

    fun hex(text: String, bytes: Int): ByteArray? {
        val clean = text.filter { it != '-' && it != ':' && !it.isWhitespace() }
        if (clean.length != bytes * 2 || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return ByteArray(bytes) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** iBeacon manufacturer data after the company ID: 02 15, UUID, major, minor, power at 1 m. */
    fun ibeacon(uuid: String, major: Int, minor: Int, txAt1m: Int): ByteArray? {
        val id = hex(uuid, 16) ?: return null
        if (major !in 0..0xFFFF || minor !in 0..0xFFFF || txAt1m !in -128..127) return null
        return byteArrayOf(0x02, 0x15) + id +
            byteArrayOf((major shr 8).toByte(), major.toByte(), (minor shr 8).toByte(), minor.toByte(), txAt1m.toByte())
    }

    /** Eddystone-UID service data: 00, power at 0 m, 10 byte namespace, 6 byte instance, 2 reserved bytes. */
    fun eddystoneUid(namespace: String, instance: String, txAt1m: Int): ByteArray? {
        val ns = hex(namespace, 10) ?: return null
        val inst = hex(instance, 6) ?: return null
        val tx0 = txAt1m + ZERO_TO_ONE_METER_DB
        if (tx0 !in -128..127) return null
        return byteArrayOf(0x00, tx0.toByte()) + ns + inst + byteArrayOf(0, 0)
    }

    /** Eddystone-URL service data: 10, power at 0 m, scheme code, at most 17 encoded URL bytes. */
    fun eddystoneUrl(url: String, txAt1m: Int): ByteArray? {
        val tx0 = txAt1m + ZERO_TO_ONE_METER_DB
        if (tx0 !in -128..127) return null
        val scheme = schemes.indexOfFirst { url.startsWith(it, ignoreCase = true) }
        // "www." only counts as part of the scheme code when the scheme is the longer one: indexOfFirst takes it first.
        if (scheme < 0) return null
        val rest = url.substring(schemes[scheme].length)
        val out = ArrayList<Byte>()
        var i = 0
        while (i < rest.length) {
            val e = expansions.indexOfFirst { rest.startsWith(it, i, ignoreCase = true) }
            if (e >= 0) { out += e.toByte(); i += expansions[e].length; continue }
            val c = rest[i]
            if (c.code <= 0x20 || c.code >= 0x7F) return null
            out += c.code.toByte(); i++
        }
        if (out.size > 17) return null
        return byteArrayOf(0x10, tx0.toByte(), scheme.toByte()) + out.toByteArray()
    }
}
