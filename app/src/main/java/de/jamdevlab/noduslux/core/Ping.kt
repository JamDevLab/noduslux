package de.jamdevlab.noduslux.core

/** One reply line of the system `ping` (toybox/iputils output). */
data class PingReply(val seq: Int, val ttl: Int?, val timeMs: Double)

/** Final statistics of a ping run. */
data class PingSummary(val transmitted: Int, val received: Int, val lossPercent: Double)

/** Parses the output of `/system/bin/ping` line by line; unknown lines return null. */
object PingParser {
    private val reply = Regex("""icmp_seq=(\d+)(?:\s+ttl=(\d+))?.*?time=([\d.]+)\s*ms""")
    private val summary = Regex("""(\d+) packets transmitted, (\d+) (?:packets )?received.*?([\d.]+)% packet loss""")
    private val noAnswer = Regex("""no answer yet for icmp_seq=(\d+)""")
    private val resolved = Regex("""^PING (\S+) \(([^)]+)\)""")

    fun reply(line: String): PingReply? = reply.find(line)?.let { m ->
        PingReply(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull(), m.groupValues[3].toDouble())
    }

    fun summary(line: String): PingSummary? = summary.find(line)?.let { m ->
        PingSummary(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toDouble())
    }

    /** With `ping -O`: the sequence number of a request that timed out. */
    fun noAnswer(line: String): Int? = noAnswer.find(line)?.groupValues?.get(1)?.toInt()

    /** The address the host name resolved to, from the first line ("PING host (1.2.3.4) ..."). */
    fun resolvedAddress(line: String): String? = resolved.find(line)?.groupValues?.get(2)
}

/** Running statistics shown while a ping is in progress. */
data class PingStats(val replies: List<PingReply> = emptyList(), val sent: Int = 0) {
    val received get() = replies.size
    val lossPercent get() = if (sent == 0) 0.0 else (sent - received).coerceAtLeast(0) * 100.0 / sent
    val minMs get() = replies.minOfOrNull { it.timeMs }
    val avgMs get() = if (replies.isEmpty()) null else replies.sumOf { it.timeMs } / replies.size
    val maxMs get() = replies.maxOfOrNull { it.timeMs }

    /** Mean absolute difference between consecutive replies (RFC 3550 style jitter, unsmoothed). */
    val jitterMs: Double?
        get() = if (replies.size < 2) null else replies.zipWithNext { a, b -> kotlin.math.abs(b.timeMs - a.timeMs) }.average()
}

/** Accepts host names and IP literals; rejects anything that could be read as a `ping` option. */
fun isValidHost(input: String): Boolean {
    val s = input.trim()
    if (s.isEmpty() || s.length > 253 || s.startsWith("-")) return false
    return s.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == ':' || it == '_' || it == '%' }
}

/** One station of a traceroute; [ip] is null when nothing answered for this TTL. */
data class TraceHop(val ttl: Int, val ip: String?, val ms: Double?, val name: String? = null, val asn: AsnInfo? = null)

/** Reads one `ping -t <ttl>` run: routers answer "From <ip> ... Time to live exceeded", the target "bytes from <ip>". */
object TraceParser {
    private val from = Regex("""[Ff]rom (\d{1,3}(?:\.\d{1,3}){3})""")

    fun hop(line: String): String? = from.find(line)?.groupValues?.get(1)

    fun reached(line: String) = "bytes from" in line
}
