package de.jamdevlab.noduslux.core

import java.net.URI

/** Binary search for the largest ping payload that passes with "do not fragment". */
class MtuSearch {
    private var lo = -1 // largest payload known to pass
    private var hi = MAX_PAYLOAD // largest payload that could still pass
    var probes = 0
        private set

    /** Next payload size to try, or null when finished. The first probe is the maximum: 1500 is the usual answer. */
    fun next(): Int? = when {
        lo >= hi -> null
        probes == 0 -> hi
        else -> (lo + hi + 1) / 2
    }

    fun report(size: Int, passed: Boolean) {
        probes++
        if (passed) lo = size else hi = size - 1
    }

    /** MTU in bytes once [next] is null; null when not even an empty packet passed. */
    val mtu: Int? get() = if (lo >= 0) lo + HEADER else null

    companion object {
        const val MAX_PAYLOAD = 1472
        /** 20 bytes IPv4 + 8 bytes ICMP. */
        const val HEADER = 28
    }
}

/** "host" or "host:port"; IPv6 literals are not supported (more than one colon). */
object HostPort {
    fun parse(input: String, defaultPort: Int): Pair<String, Int>? {
        val s = input.trim()
        val parts = s.split(':')
        if (parts.size > 2) return null
        val host = parts[0]
        val port = if (parts.size == 2) parts[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null else defaultPort
        return if (isValidHost(host)) host to port else null
    }
}

data class TlsInfo(
    val protocol: String,
    val cipher: String,
    val subject: String?,
    val issuer: String?,
    val notBefore: Long,
    val notAfter: Long,
    val names: List<String>,
    val chainLength: Int,
)

object CertMath {
    fun daysLeft(notAfterMs: Long, nowMs: Long): Long = Math.floorDiv(notAfterMs - nowMs, 86_400_000L)

    /** More than 30 days good, more than 7 fair, else poor (also when expired). */
    fun quality(days: Long): Quality = when {
        days > 30 -> Quality.GOOD
        days > 7 -> Quality.FAIR
        else -> Quality.POOR
    }

    /** One attribute (CN, O, ...) of an RFC 2253 distinguished name, unescaped; null when missing. */
    fun attribute(dn: String, key: String): String? =
        Regex("""(?:^|,)$key=((?:\\.|[^,\\])*)""").find(dn)?.groupValues?.get(1)
            ?.replace(Regex("""\\(.)"""), "$1")?.takeIf { it.isNotEmpty() }

    /** Name for display: CN, else O, else the whole DN. */
    fun display(dn: String): String = attribute(dn, "CN") ?: attribute(dn, "O") ?: dn
}

data class HttpResult(
    val code: Int,
    val message: String,
    val ttfbMs: Long,
    val headers: List<Pair<String, String>>,
    val body: String?,
    /** Bytes of the body that were read (at most the read limit, see [truncated]). */
    val sizeBytes: Int = 0,
    /** Request start until the body was read, in ms. */
    val totalMs: Long = ttfbMs,
    val truncated: Boolean = false,
)

object HttpTarget {
    /** Adds "https://" when there is no scheme; null for anything that is not an http(s) address. */
    fun normalize(input: String): String? {
        val s = input.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        val url = if ("://" in s) s else "https://$s"
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        return if (uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrEmpty()) url else null
    }

    /** 2xx good, 3xx fair, 4xx/5xx poor. */
    fun quality(code: Int): Quality = when (code) {
        in 200..299 -> Quality.GOOD
        in 300..399 -> Quality.FAIR
        in 400..599 -> Quality.POOR
        else -> Quality.UNKNOWN
    }
}

data class MdnsService(val name: String, val type: String, val host: String?, val port: Int, val txt: Map<String, String> = emptyMap())

object MdnsTypes {
    private val NAMES = linkedMapOf(
        "_http._tcp" to "Web server (HTTP)",
        "_ipp._tcp" to "Printer (IPP)",
        "_printer._tcp" to "Printer (LPD)",
        "_airplay._tcp" to "AirPlay",
        "_raop._tcp" to "AirPlay audio",
        "_googlecast._tcp" to "Google Cast",
        "_smb._tcp" to "File sharing (SMB)",
        "_ssh._tcp" to "SSH",
        "_hap._tcp" to "HomeKit",
        "_spotify-connect._tcp" to "Spotify Connect",
        "_workstation._tcp" to "Workstation",
    )
    val BROWSE: List<String> = NAMES.keys.toList()

    /** Android reports "_http._tcp." with a trailing dot. */
    fun normalize(type: String): String = type.trim().trimEnd('.')

    fun label(type: String): String = NAMES[normalize(type)] ?: normalize(type)

    /** A device name the service instance carries, for the few types where the instance is the device's own name. */
    fun deviceName(s: MdnsService): String? = when (normalize(s.type)) {
        "_googlecast._tcp" -> s.txt["fn"]
        "_airplay._tcp", "_hap._tcp", "_spotify-connect._tcp" -> s.name
        "_raop._tcp" -> s.name.substringAfter('@')
        else -> null
    }?.takeIf { it.isNotBlank() }
}

data class SsdpDevice(val ip: String, val server: String?, val types: List<String>)

object Ssdp {
    fun search(st: String) = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
    val SEARCH = search("ssdp:all")

    /** Header lines of a reply with upper-case names (LOCATION, SERVER, ST, USN ...). */
    fun parse(text: String): Map<String, String> = text.lineSequence().drop(1).mapNotNull { line ->
        val i = line.indexOf(':')
        if (i <= 0) null else line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim()
    }.toMap()

    /** One entry per sender IP, in address order; [replies] are (sender IP, reply text). */
    fun group(replies: List<Pair<String, String>>): List<SsdpDevice> =
        replies.groupBy({ it.first }, { parse(it.second) }).map { (ip, headers) ->
            SsdpDevice(ip, headers.firstNotNullOfOrNull { it["SERVER"] }, headers.mapNotNull { it["ST"] ?: it["NT"] }.distinct())
        }.sortedBy { Ipv4.parse(it.ip)?.toLong()?.and(0xFFFFFFFFL) ?: Long.MAX_VALUE }
}

object TcpPayload {
    fun encode(text: String, crlf: Boolean): ByteArray = (if (crlf) text + "\r\n" else text).toByteArray()

    /** Text for display: printable ASCII and line feeds stay, every other byte becomes "·". */
    fun printable(bytes: ByteArray): String = buildString {
        bytes.forEach { b ->
            val c = b.toInt() and 0xFF
            append(if (c in 0x20..0x7E || c == 0x0A) c.toChar() else '·')
        }
    }
}
