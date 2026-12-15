package de.jamdevlab.noduslux.core

import org.json.JSONArray
import org.json.JSONException
import kotlin.random.Random

// --- IPv6 ---

enum class V6Scope { GLOBAL, ULA, LINK_LOCAL, OTHER }

/** [temporary]: privacy address (null when the system does not tell). [eui64]: interface ID derived from the MAC address. */
data class V6Address(val address: String, val scope: V6Scope, val prefix: Int, val temporary: Boolean?, val eui64: Boolean = false)

enum class V6Verdict { WORKS, LOCAL_ONLY, OFF }

enum class V6Config { SLAAC, DHCPV6, UNKNOWN }

object Ipv6Check {
    /** [bytes]: the 16 address bytes. */
    fun scope(bytes: ByteArray): V6Scope {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return when {
            b0 == 0xFE && (b1 and 0xC0) == 0x80 -> V6Scope.LINK_LOCAL // fe80::/10
            (b0 and 0xFE) == 0xFC -> V6Scope.ULA                       // fc00::/7
            (b0 and 0xE0) == 0x20 -> V6Scope.GLOBAL                    // 2000::/3
            else -> V6Scope.OTHER
        }
    }

    /** EUI-64 interface IDs carry ff:fe in the middle (RFC 4291). */
    fun isEui64(bytes: ByteArray) = (bytes[11].toInt() and 0xFF) == 0xFF && (bytes[12].toInt() and 0xFF) == 0xFE

    /**
     * Best effort: SLAAC addresses sit in a /64 and are often temporary or EUI-64; DHCPv6 (IA_NA) hands out single /128 addresses.
     * Android does not report how an address was configured, so this is a guess.
     */
    fun guessConfig(addresses: List<V6Address>): V6Config {
        val usable = addresses.filter { it.scope == V6Scope.GLOBAL || it.scope == V6Scope.ULA }
        return when {
            usable.isEmpty() -> V6Config.UNKNOWN
            usable.any { it.temporary == true || it.eui64 || it.prefix == 64 } -> V6Config.SLAAC
            usable.all { it.prefix == 128 } -> V6Config.DHCPV6
            else -> V6Config.UNKNOWN
        }
    }

    /** [reachable]: outbound connection to a public IPv6 host worked. */
    fun verdict(addresses: List<V6Address>, reachable: Boolean?): V6Verdict = when {
        reachable == true -> V6Verdict.WORKS
        addresses.none { it.scope == V6Scope.GLOBAL || it.scope == V6Scope.ULA } -> V6Verdict.OFF
        else -> V6Verdict.LOCAL_ONLY
    }
}

// --- Captive portal ---

enum class CaptiveState { OPEN, PORTAL, NO_ANSWER }

object Captive {
    const val PROBE_URL = "http://connectivitycheck.gstatic.com/generate_204"

    /** [code]: HTTP status of the probe (null = no answer); [systemFlag]: Android's own CAPTIVE_PORTAL flag. */
    fun state(code: Int?, systemFlag: Boolean): CaptiveState = when {
        systemFlag -> CaptiveState.PORTAL
        code == null -> CaptiveState.NO_ANSWER
        code == 204 -> CaptiveState.OPEN
        else -> CaptiveState.PORTAL // a portal answers 200 with its page, or redirects (3xx)
    }

    /** Only http(s) targets are ever opened. */
    fun isWebUrl(url: String?) = url != null && (url.startsWith("http://") || url.startsWith("https://"))

    fun redirect(code: Int?, location: String?): String? = location?.takeIf { code in 300..399 && isWebUrl(it) }
}

// --- SNTP (RFC 4330) ---

data class NtpResult(val offsetMs: Double, val delayMs: Double, val stratum: Int)

object Sntp {
    private const val EPOCH_OFFSET = 2_208_988_800L // seconds between 1900 and 1970
    const val SIZE = 48

    /** Client request (LI 0, version 4, mode 3) with [t1Ms] as transmit timestamp. */
    fun request(t1Ms: Long): ByteArray = ByteArray(SIZE).also {
        it[0] = 0x23
        val sec = t1Ms / 1000 + EPOCH_OFFSET
        val frac = (t1Ms % 1000) * (1L shl 32) / 1000
        for (i in 0..3) { it[40 + i] = (sec shr (24 - 8 * i)).toByte(); it[44 + i] = (frac shr (24 - 8 * i)).toByte() }
    }

    private fun readMs(b: ByteArray, off: Int): Double {
        var sec = 0L; var frac = 0L
        for (i in 0..3) { sec = (sec shl 8) or (b[off + i].toLong() and 0xFF); frac = (frac shl 8) or (b[off + 4 + i].toLong() and 0xFF) }
        return (sec - EPOCH_OFFSET) * 1000.0 + frac * 1000.0 / (1L shl 32)
    }

    /**
     * Offset and delay of the server answer. [t1Ms] must be the value given to [request]; [t4Ms] is the arrival time on the local clock.
     * Null for short packets, a wrong mode, an unsynchronised server, a kiss-of-death (stratum 0) or an answer to another request.
     */
    fun parse(reply: ByteArray, t1Ms: Long, t4Ms: Double): NtpResult? {
        if (reply.size < SIZE) return null
        val li = (reply[0].toInt() and 0xFF) shr 6
        val mode = reply[0].toInt() and 7
        val stratum = reply[1].toInt() and 0xFF
        if (mode != 4 || li == 3 || stratum !in 1..15) return null
        // The originate timestamp must echo our transmit timestamp.
        if (!request(t1Ms).copyOfRange(40, 48).contentEquals(reply.copyOfRange(24, 32))) return null
        val t2 = readMs(reply, 32)
        val t3 = readMs(reply, 40)
        if (reply.copyOfRange(40, 48).all { it.toInt() == 0 }) return null
        val t1 = t1Ms.toDouble()
        return NtpResult(((t2 - t1) + (t3 - t4Ms)) / 2, (t4Ms - t1) - (t3 - t2), stratum)
    }
}

// --- DNS leak test (bash.ws) ---

/** A host seen by the leak test server. */
data class LeakHost(val ip: String, val country: String?, val asn: Int?, val org: String?)

data class LeakReport(val client: LeakHost?, val resolvers: List<LeakHost>)

enum class LeakVerdict { NONE, VPN_MATCH, VPN_OTHER, ISP, OTHER }

object DnsLeak {
    const val DOMAIN = "bash.ws"
    const val LOOKUPS = 8

    fun newId(random: Random = Random.Default): String = "%016x".format(random.nextLong())

    /** Unique names under the test domain; resolving them makes the resolver contact the test server. */
    fun names(id: String): List<String> = (1..LOOKUPS).map { "$it.$id.$DOMAIN" }

    fun url(id: String) = "https://$DOMAIN/dnsleak/test/$id?json"

    private val asnPattern = Regex("""AS(\d+)""")

    /** Entries of type "ip" are the caller, "dns" the resolvers; "conclusion" is the service's own text and ignored. */
    fun parse(json: String): LeakReport? {
        val entries = try { JSONArray(json) } catch (_: JSONException) { return null }
        var client: LeakHost? = null
        val resolvers = mutableListOf<LeakHost>()
        for (i in 0 until entries.length()) {
            val o = entries.optJSONObject(i) ?: continue
            val host = LeakHost(
                o.optString("ip"),
                o.optString("country").uppercase().ifBlank { null },
                asnPattern.find(o.optString("asn"))?.groupValues?.get(1)?.toIntOrNull(),
                o.optString("org").ifBlank { null },
            )
            when (o.optString("type")) { "ip" -> if (client == null) client = host; "dns" -> resolvers += host }
        }
        return LeakReport(client, resolvers)
    }

    /**
     * Compares the network of the resolvers with the network the server saw the connection from (the VPN exit when a VPN is on).
     * Best effort: a VPN that uses its own public resolvers also shows up as [LeakVerdict.VPN_OTHER].
     */
    fun verdict(report: LeakReport, vpn: Boolean): LeakVerdict {
        if (report.resolvers.isEmpty()) return LeakVerdict.NONE
        val clientAsn = report.client?.asn
        val same = clientAsn != null && report.resolvers.all { it.asn == clientAsn }
        return when {
            vpn -> if (same) LeakVerdict.VPN_MATCH else LeakVerdict.VPN_OTHER
            else -> if (same) LeakVerdict.ISP else LeakVerdict.OTHER
        }
    }
}

// --- Team Cymru IP to ASN ---

data class AsnInfo(val asn: Int, val name: String?, val country: String?) {
    /** "AS3320 DTAG (DE)" */
    val label get() = "AS$asn" + (name?.let { " $it" } ?: "") + (country?.let { " ($it)" } ?: "")
}

object Cymru {
    /** Hop addresses worth a lookup: not private, shared (CGNAT), loopback, link-local, test or multicast ranges. */
    fun isPublicV4(ip: String): Boolean {
        val v = Ipv4.parse(ip) ?: return false
        val a = v ushr 24 and 255
        val b = v ushr 16 and 255
        return !(a == 0 || a == 10 || a == 127 || a >= 224 ||
            (a == 100 && b in 64..127) || (a == 169 && b == 254) || (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) || (a == 192 && b == 0 && (v ushr 8 and 255) == 0) || (a == 198 && b in 18..19))
    }

    /** DNS name for the origin lookup: 1.1.1.1 -> 1.1.1.1.origin.asn.cymru.com (the bytes are reversed). */
    fun originName(ip: String): String? =
        if (!isPublicV4(ip)) null else ip.split('.').reversed().joinToString(".") + ".origin.asn.cymru.com"

    fun asnName(asn: Int) = "AS$asn.asn.cymru.com"

    /** "13335 | 1.1.1.0/24 | US | apnic | 2011-08-11": first origin AS and country. */
    fun parseOrigin(txt: String): AsnInfo? {
        val f = txt.split('|').map { it.trim() }
        val asn = f.getOrNull(0)?.split(' ')?.firstOrNull()?.toIntOrNull() ?: return null
        return AsnInfo(asn, null, f.getOrNull(2)?.ifBlank { null })
    }

    /** "13335 | US | arin | 2010-07-14 | CLOUDFLARENET, US": the short name is the first word of the last field. */
    fun parseName(txt: String): String? =
        txt.split('|').getOrNull(4)?.trim()?.split(' ', ',')?.firstOrNull()?.ifBlank { null }

    /** "AS3320 DTAG (DE) -> AS13335 CLOUDFLARENET (US)": hops without an AS are skipped, repeats collapsed. */
    fun path(hops: List<AsnInfo?>): List<AsnInfo> =
        hops.filterNotNull().fold(emptyList()) { acc, a -> if (acc.lastOrNull()?.asn == a.asn) acc else acc + a }
}
