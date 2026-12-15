package de.jamdevlab.noduslux.core

/** Where a device name came from, best first. */
enum class NameSource { USER, MDNS, MDNS_SERVICE, NETBIOS, LLMNR, SSDP, DNS }

object LanNames {
    /** The name of the best source; blank names and the bare IP do not count. */
    fun best(names: Map<NameSource, String>, ip: String? = null): String? =
        NameSource.entries.firstNotNullOfOrNull { s -> names[s]?.let(::clean)?.takeIf { it.isNotEmpty() && it != ip } }

    /** "Living-Room.local." -> "Living-Room". */
    fun clean(raw: String): String = raw.trim().trimEnd('.').removeSuffix(".local").removeSuffix(".localdomain").trim()
}

/** NetBIOS node status (UDP 137): the reply lists the host's names and, on Windows, its MAC address. */
object Nbns {
    data class Result(val name: String?, val mac: String?)

    /** NBSTAT query for the wildcard name "*". */
    fun statusQuery(id: Int): ByteArray {
        val out = ArrayList<Byte>()
        fun u16(v: Int) { out += (v shr 8).toByte(); out += v.toByte() }
        u16(id); u16(0); u16(1); u16(0); u16(0); u16(0)
        out += 32
        // First-level encoding: each byte becomes two letters 'A' + nibble; "*" + 15 NULs.
        (listOf('*'.code) + List(15) { 0 }).forEach { out += ('A'.code + (it shr 4)).toByte(); out += ('A'.code + (it and 15)).toByte() }
        out += 0
        u16(0x21); u16(1)
        return out.toByteArray()
    }

    /** The workstation name (suffix 0x00, not a group) and the MAC; null parts when absent or malformed. */
    fun parse(b: ByteArray): Result {
        try {
            if (b.size < 12 || (b[2].toInt() and 0x80) == 0) return Result(null, null) // not a response
            var p = 12
            // Answer name: a compression pointer or a label sequence.
            while (true) {
                val len = b[p].toInt() and 0xFF
                if (len and 0xC0 == 0xC0) { p += 2; break }
                p += 1 + len
                if (len == 0) break
            }
            p += 10 // type, class, ttl, rdlength
            val count = b[p++].toInt() and 0xFF
            var name: String? = null
            repeat(count) {
                val raw = String(b, p, 15, Charsets.ISO_8859_1).trim()
                val suffix = b[p + 15].toInt() and 0xFF
                val group = (b[p + 16].toInt() and 0x80) != 0
                if (name == null && suffix == 0 && !group && raw.isNotEmpty()) name = raw
                p += 18
            }
            val mac = (0 until 6).map { b[p + it].toInt() and 0xFF }.takeIf { m -> m.any { it != 0 } }
                ?.joinToString(":") { "%02x".format(it) }
            return Result(name, mac)
        } catch (_: IndexOutOfBoundsException) {
            return Result(null, null)
        }
    }
}

/** One resource record; [text] is the PTR/SRV target or the A address, [txt] the TXT key/values. */
data class DnsRecord(val name: String, val type: Int, val text: String = "", val port: Int = 0, val txt: Map<String, String> = emptyMap())

/** Minimal DNS wire format, enough for mDNS (UDP 5353) and LLMNR (UDP 5355) reverse lookups and service records. */
object DnsWire {
    const val A = 1
    const val PTR = 12
    const val TXT = 16
    const val SRV = 33

    /** "192.168.1.5" -> "5.1.168.192.in-addr.arpa". */
    fun reverseName(ip: String): String? = Ipv4.parse(ip)?.let { ip.split('.').reversed().joinToString(".") + ".in-addr.arpa" }

    /** One-question query. [unicast] sets the mDNS "QU" bit so the host answers us directly. */
    fun query(id: Int, name: String, type: Int, unicast: Boolean = false): ByteArray {
        val out = ArrayList<Byte>()
        fun u16(v: Int) { out += (v shr 8).toByte(); out += v.toByte() }
        u16(id); u16(0); u16(1); u16(0); u16(0); u16(0)
        name.trimEnd('.').split('.').forEach { l -> out += l.length.toByte(); l.forEach { out += it.code.toByte() } }
        out += 0
        u16(type); u16(if (unicast) 0x8001 else 1)
        return out.toByteArray()
    }

    /** Answer and additional records of a response; empty for queries and malformed packets. */
    fun parse(b: ByteArray): List<DnsRecord> {
        try {
            if (b.size < 12 || (b[2].toInt() and 0x80) == 0) return emptyList()
            fun u16(p: Int) = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)
            var p = 12
            repeat(u16(4)) { p = name(b, p).second + 4 }
            val records = ArrayList<DnsRecord>()
            repeat(u16(6) + u16(8) + u16(10)) {
                val (n, after) = name(b, p)
                val type = u16(after)
                val len = u16(after + 8)
                val d = after + 10
                records += when (type) {
                    PTR -> DnsRecord(n, type, name(b, d).first)
                    SRV -> DnsRecord(n, type, name(b, d + 6).first, u16(d + 4))
                    TXT -> DnsRecord(n, type, txt = txt(b, d, d + len))
                    A -> DnsRecord(n, type, (0 until 4).joinToString(".") { "${b[d + it].toInt() and 0xFF}" })
                    else -> DnsRecord(n, type)
                }
                p = d + len
            }
            return records
        } catch (_: IndexOutOfBoundsException) {
            return emptyList()
        }
    }

    private fun txt(b: ByteArray, from: Int, to: Int): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        var p = from
        while (p < to) {
            val len = b[p].toInt() and 0xFF
            val s = String(b, p + 1, len, Charsets.UTF_8)
            val i = s.indexOf('=')
            if (i > 0) m[s.substring(0, i)] = s.substring(i + 1)
            p += 1 + len
        }
        return m
    }

    /** Reads a possibly compressed name at [start]; returns it with the position after it. */
    private fun name(b: ByteArray, start: Int): Pair<String, Int> {
        val labels = ArrayList<String>()
        var p = start
        var end = -1
        var jumps = 0
        while (true) {
            val len = b[p].toInt() and 0xFF
            when {
                len == 0 -> { if (end < 0) end = p + 1; break }
                len and 0xC0 == 0xC0 -> {
                    if (end < 0) end = p + 2
                    if (++jumps > 16) throw IndexOutOfBoundsException("pointer loop")
                    p = ((len and 0x3F) shl 8) or (b[p + 1].toInt() and 0xFF)
                }
                else -> { labels += String(b, p + 1, len, Charsets.UTF_8); p += 1 + len }
            }
        }
        return labels.joinToString(".") to end
    }
}
