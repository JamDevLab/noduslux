package de.jamdevlab.noduslux.core

import java.io.ByteArrayOutputStream

/** WHOIS answer parsing: referral from IANA and a few key fields out of free-form registry text. */
object WhoisParse {
    /** Field keys; the UI translates them. */
    private val LABELS = mapOf(
        "registrar" to "registrar",
        "creation date" to "created", "created" to "created", "registered" to "created", "created date" to "created",
        "registry expiry date" to "expires", "registrar registration expiration date" to "expires",
        "expiry date" to "expires", "expires" to "expires", "paid-till" to "expires", "expire date" to "expires",
        "name server" to "nameserver", "nserver" to "nameserver", "nameserver" to "nameserver",
        "netname" to "netname",
        "orgname" to "org", "org-name" to "org", "owner" to "org",
        "country" to "country",
        "cidr" to "cidr", "inetnum" to "cidr", "inet6num" to "cidr", "netrange" to "cidr",
    )

    private fun lines(text: String): List<Pair<String, String>> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("%") && !it.startsWith("#") }
        .mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
        }
        .filter { it.second.isNotEmpty() }
        .toList()

    /** The registry server named by IANA ("refer:" for IPs, "whois:" for TLDs), or null. */
    fun referral(text: String): String? = lines(text)
        .firstOrNull { it.first == "refer" || it.first == "whois" }?.second
        ?.substringBefore(' ')?.takeIf { isValidHost(it) }

    /** (key, value) pairs in order of appearance; single-value keys keep the first hit, name servers all (unique). */
    fun fields(text: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for ((k, v) in lines(text)) {
            val key = LABELS[k] ?: continue
            if (key == "nameserver") {
                if (out.none { it.first == key && it.second.equals(v, true) }) out += key to v.lowercase()
            } else if (out.none { it.first == key }) out += key to v
        }
        return out
    }
}

/** Cloudflare's /cdn-cgi/trace answer: key=value lines. */
data class TraceInfo(val ip: String?, val loc: String?, val colo: String?, val warp: String?)

object CloudflareTrace {
    fun parse(text: String): TraceInfo {
        val map = text.lineSequence().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1).trim() } }.toMap()
        return TraceInfo(map["ip"]?.ifEmpty { null }, map["loc"]?.ifEmpty { null }, map["colo"]?.ifEmpty { null }, map["warp"]?.ifEmpty { null })
    }
}

/** Minimal DNS over UDP: one A question out, header fields of the answer back. */
object DnsPacket {
    class Reply(val id: Int, val rcode: Int, val answers: Int)

    fun query(id: Int, name: String, type: Int = 1): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id shr 8); out.write(id and 0xFF)
        out.write(0x01); out.write(0x00) // flags: recursion desired
        out.write(0); out.write(1)      // one question
        repeat(6) { out.write(0) }      // no answer, authority or additional records
        for (label in name.trim('.').split('.')) {
            val b = label.toByteArray(Charsets.US_ASCII)
            require(b.size in 1..63) { "bad label" }
            out.write(b.size); out.write(b)
        }
        out.write(0)
        out.write(0); out.write(type) // type A (1) or TXT (16)
        out.write(0); out.write(1) // class IN
        return out.toByteArray()
    }

    /** Null when the packet is too short or not a response. */
    fun parse(data: ByteArray): Reply? {
        if (data.size < 12) return null
        val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        if (flags and 0x8000 == 0) return null
        return Reply(
            id = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF),
            rcode = flags and 0xF,
            answers = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF),
        )
    }

    /** Text of all TXT answers (character strings joined); empty when there are none or the packet is malformed. */
    fun txtAnswers(data: ByteArray): List<String> {
        fun u16(i: Int) = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
        /** Index after a (possibly compressed) name starting at [start]. */
        fun skipName(start: Int): Int {
            var i = start
            while (i < data.size) {
                val len = data[i].toInt() and 0xFF
                if (len == 0) return i + 1
                if (len and 0xC0 == 0xC0) return i + 2
                i += len + 1
            }
            return data.size
        }
        if (data.size < 12) return emptyList()
        var i = 12
        repeat(u16(4)) { i = skipName(i) + 4 }
        val out = mutableListOf<String>()
        repeat(u16(6)) {
            i = skipName(i)
            if (i + 10 > data.size) return out
            val type = u16(i); val rdLen = u16(i + 8)
            i += 10
            if (i + rdLen > data.size) return out
            if (type == 16) {
                val text = StringBuilder(); var j = i
                while (j < i + rdLen) {
                    val l = data[j].toInt() and 0xFF
                    if (j + 1 + l > i + rdLen) break
                    text.append(String(data, j + 1, l, Charsets.US_ASCII)); j += l + 1
                }
                out += text.toString()
            }
            i += rdLen
        }
        return out
    }

    /** NOERROR and NXDOMAIN both mean the resolver answered; the random-name probe expects NXDOMAIN. */
    fun answered(reply: Reply?, id: Int) = reply != null && reply.id == id && (reply.rcode == 0 || reply.rcode == 3)
}

/** Per-resolver benchmark numbers. [times] are the fixed domains, [uncached] the random-name queries. */
data class ResolverStat(val name: String, val address: String, val times: List<Double>, val uncached: List<Double>, val failures: Int) {
    val median: Double? get() = Stats.median(times)
    val uncachedMedian: Double? get() = Stats.median(uncached)
}

object DnsBench {
    val PUBLIC = listOf("Cloudflare" to "1.1.1.1", "Google" to "8.8.8.8", "Quad9" to "9.9.9.9", "AdGuard" to "94.140.14.14", "OpenDNS" to "208.67.222.222")
    val DOMAINS = listOf("google.com", "wikipedia.org", "amazon.de")

    /** Fastest median first; resolvers that never answered go last. */
    fun sort(stats: List<ResolverStat>): List<ResolverStat> = stats.sortedWith(compareBy({ it.median == null }, { it.median }))

    /** System servers first (named by [systemName]), then the public ones, without duplicates. */
    fun resolvers(system: List<String>, systemName: String): List<Pair<String, String>> =
        (system.map { systemName to it } + PUBLIC).distinctBy { it.second }
}

object Stats {
    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Mean absolute difference of consecutive samples. */
    fun jitter(values: List<Double>): Double? =
        if (values.size < 2) null else values.zipWithNext { a, b -> kotlin.math.abs(b - a) }.average()
}

object Rate {
    fun mbps(bytes: Long, nanos: Long): Double = if (nanos <= 0) 0.0 else bytes * 8.0 * 1_000 / nanos

    /** Next request size: grow while a request finishes quickly, so slow links are not flooded. */
    fun nextSize(previous: Int, elapsedNanos: Long, max: Int): Int =
        if (elapsedNanos < 1_000_000_000L) minOf(previous.toLong() * 4, max.toLong()).toInt() else previous
}

/** Turns a running byte counter into one Mbit/s value per interval. */
class RateMeter(private val intervalNanos: Long, private val startNanos: Long) {
    private var lastBytes = 0L
    private var lastTime = startNanos

    /** The rate of the finished interval, or null while it is still running. */
    fun update(totalBytes: Long, nowNanos: Long): Double? {
        if (nowNanos - lastTime < intervalNanos) return null
        val rate = Rate.mbps(totalBytes - lastBytes, nowNanos - lastTime)
        lastBytes = totalBytes; lastTime = nowNanos
        return rate
    }
}

/** iperf3 control protocol (TCP only): state codes, cookie and JSON blobs. JSON is built by hand, it is tiny. */
object Iperf {
    const val TEST_START = 1
    const val TEST_RUNNING = 2
    const val TEST_END = 4
    const val PARAM_EXCHANGE = 9
    const val CREATE_STREAMS = 10
    const val EXCHANGE_RESULTS = 13
    const val DISPLAY_RESULTS = 14
    const val IPERF_DONE = 16
    const val ACCESS_DENIED = -1
    const val SERVER_ERROR = -2
    const val COOKIE_SIZE = 37
    const val BLOCK = 128 * 1024
    const val DEFAULT_PORT = 5201
    const val SINK_PORT = 5001

    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

    /** 36 random characters plus a terminating NUL. */
    fun cookie(random: java.util.Random = java.security.SecureRandom()): ByteArray =
        ByteArray(COOKIE_SIZE) { if (it == COOKIE_SIZE - 1) 0 else ALPHABET[random.nextInt(ALPHABET.length)].code.toByte() }

    fun params(seconds: Int, reverse: Boolean): String =
        """{"tcp":true,"omit":0,"time":$seconds,"parallel":1,"len":$BLOCK${if (reverse) ""","reverse":true""" else ""},"client_version":"3.9"}"""

    fun results(bytes: Long, seconds: Double): String =
        """{"cpu_util_total":0,"cpu_util_user":0,"cpu_util_system":0,"sender_has_retransmits":-1,"streams":[{"id":1,"bytes":$bytes,"retransmits":-1,"jitter":0,"errors":0,"omitted_errors":0,"packets":0,"omitted_packets":0,"start_time":0,"end_time":$seconds}]}"""

    /** JSON blobs travel with a 4-byte big-endian length. */
    fun frame(json: String): ByteArray {
        val body = json.toByteArray(Charsets.UTF_8)
        return byteArrayOf((body.size ushr 24).toByte(), (body.size ushr 16).toByte(), (body.size ushr 8).toByte(), body.size.toByte()) + body
    }

    fun frameLength(header: ByteArray): Int =
        ((header[0].toInt() and 0xFF) shl 24) or ((header[1].toInt() and 0xFF) shl 16) or ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
}
