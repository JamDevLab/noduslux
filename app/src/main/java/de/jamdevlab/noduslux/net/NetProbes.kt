package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.CloudflareTrace
import de.jamdevlab.noduslux.core.DnsPacket
import de.jamdevlab.noduslux.core.Iperf
import de.jamdevlab.noduslux.core.Rate
import de.jamdevlab.noduslux.core.SpeedProvider
import de.jamdevlab.noduslux.core.RateMeter
import de.jamdevlab.noduslux.core.Stats
import de.jamdevlab.noduslux.core.TraceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** Whois text and the server that answered. */
data class WhoisResult(val server: String, val text: String)

data class LatencyResult(val medianMs: Double, val jitterMs: Double?)

/** Internet tools: every call is one user action and ends by itself. Throws IOException with a short code or the system message. */
object NetProbes {
    private fun nanos() = System.nanoTime()

    // --- WHOIS ---

    private fun whoisQuery(server: String, query: String): String =
        Socket().use { s ->
            s.connect(InetSocketAddress(server, 43), 5_000)
            s.soTimeout = 10_000
            s.getOutputStream().apply { write("$query\r\n".toByteArray()); flush() }
            // 64 KB is plenty for the text; a runaway server is cut off there.
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (out.size() < 64 * 1024) {
                val n = s.getInputStream().read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        }

    /** Asks IANA, follows its referral once. [referral] extracts the registry server from the IANA text. */
    suspend fun whois(query: String, referral: (String) -> String?): WhoisResult = withContext(Dispatchers.IO) {
        val iana = whoisQuery("whois.iana.org", query)
        val server = referral(iana)
        if (server == null) WhoisResult("whois.iana.org", iana) else WhoisResult(server, whoisQuery(server, query))
    }

    // --- Public IP (Cloudflare) ---

    /** Literal addresses pick the IP family; Cloudflare's certificate covers them. Null when that family is unreachable. */
    suspend fun publicIp(ipv6: Boolean): TraceInfo? = withContext(Dispatchers.IO) {
        val url = if (ipv6) "https://[2606:4700:4700::1111]/cdn-cgi/trace" else "https://1.1.1.1/cdn-cgi/trace"
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 5_000; c.readTimeout = 5_000
            try { CloudflareTrace.parse(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }) } finally { c.disconnect() }
        } catch (_: IOException) { null }
    }

    // --- DNS benchmark ---

    /** Milliseconds for one A query over UDP, or null on timeout / error answer. */
    suspend fun dnsQuery(server: String, name: String): Double? = withContext(Dispatchers.IO) {
        try {
            DatagramSocket().use { s ->
                s.soTimeout = 2_000
                val id = Random.nextInt(65536)
                val q = DnsPacket.query(id, name)
                val t0 = nanos()
                s.send(DatagramPacket(q, q.size, InetAddress.getByName(server), 53))
                val p = DatagramPacket(ByteArray(1500), 1500)
                s.receive(p)
                val ms = (nanos() - t0) / 1e6
                if (DnsPacket.answered(DnsPacket.parse(p.data.copyOf(p.length)), id)) ms else null
            }
        } catch (_: IOException) { null }
    }

    // --- Speed test (provider chosen by the user, see SpeedProviders) ---

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 10_000
    }

    /** Round trips of empty downloads (HEAD for plain files); the first one (TLS handshake) is dropped. */
    suspend fun latency(p: SpeedProvider): LatencyResult = withContext(Dispatchers.IO) {
        val samples = (0..8).map {
            ensureActive()
            val t0 = nanos()
            val c = open(p.latencyUrl())
            try {
                c.requestMethod = p.latencyMethod
                if (c.responseCode !in 200..299) throw IOException("http_status")
                if (p.latencyMethod == "GET") c.inputStream.use { it.readBytes() }
            } finally { c.disconnect() }
            (nanos() - t0) / 1e6
        }.drop(1)
        LatencyResult(Stats.median(samples)!!, Stats.jitter(samples))
    }

    /** Downloads growing files for [seconds]; [onRate] gets Mbit/s every half second. Returns the overall Mbit/s. */
    suspend fun download(p: SpeedProvider, seconds: Int, onRate: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val start = nanos(); val limit = seconds * 1_000_000_000L
        val meter = RateMeter(500_000_000, start)
        var total = 0L; var size = 100_000
        val buf = ByteArray(64 * 1024)
        while (nanos() - start < limit) {
            val t0 = nanos()
            val c = open(p.downloadUrl(size))
            try {
                if (c.responseCode != 200) throw IOException("http_status")
                c.inputStream.use { input ->
                    while (nanos() - start < limit) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        meter.update(total, nanos())?.let(onRate)
                    }
                }
            } finally { c.disconnect() }
            size = Rate.nextSize(size, nanos() - t0, 25_000_000)
        }
        Rate.mbps(total, nanos() - start)
    }

    /**
     * Uploads growing bodies for [seconds]. Bytes are counted as written to the socket, so the OS buffer
     * (a few hundred KB) is counted slightly early; negligible over 10 s.
     * shortcut: a request in flight is not cut at the deadline, so the run can overshoot by one request (max 5 MB).
     */
    suspend fun upload(p: SpeedProvider, seconds: Int, onRate: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val start = nanos(); val limit = seconds * 1_000_000_000L
        val meter = RateMeter(500_000_000, start)
        var total = 0L; var size = 100_000
        val chunk = ByteArray(32 * 1024)
        while (nanos() - start < limit) {
            val t0 = nanos()
            val c = open(p.uploadUrl() ?: throw IOException("no_upload"))
            try {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/octet-stream")
                c.setFixedLengthStreamingMode(size)
                c.outputStream.use { out ->
                    var left = size
                    while (left > 0) {
                        ensureActive()
                        val n = minOf(left, chunk.size)
                        out.write(chunk, 0, n)
                        left -= n; total += n
                        meter.update(total, nanos())?.let(onRate)
                    }
                }
                if (c.responseCode != 200) throw IOException("http_status")
                c.inputStream.use { it.readBytes() }
            } finally { c.disconnect() }
            size = Rate.nextSize(size, nanos() - t0, 5_000_000)
        }
        Rate.mbps(total, nanos() - start)
    }

    // --- iperf3 client and TCP sink ---

    /** Closes the sockets as soon as the coroutine is cancelled: blocking writes do not notice cancellation. */
    private suspend fun <T> closingOnCancel(sockets: MutableList<Closeable>, block: suspend () -> T): T = coroutineScope {
        val watcher = launch(Dispatchers.IO) { try { awaitCancellation() } finally { sockets.forEach { runCatching { it.close() } } } }
        try { block() } finally { watcher.cancel() }
    }

    private fun connect(host: String, port: Int, sockets: MutableList<Closeable>): Socket =
        Socket().also { sockets += it; it.connect(InetSocketAddress(host, port), 5_000) }

    /** Sends zeros for [seconds], or reads for [seconds] when [receive]. Returns the overall Mbit/s. */
    private fun dataPhase(s: Socket, seconds: Int, receive: Boolean, onRate: (Double) -> Unit, scope: CoroutineScope): Pair<Long, Long> {
        val start = nanos(); val limit = seconds * 1_000_000_000L
        val meter = RateMeter(1_000_000_000, start)
        val buf = ByteArray(Iperf.BLOCK)
        var total = 0L
        s.soTimeout = 1_000
        while (nanos() - start < limit) {
            scope.ensureActive()
            if (receive) {
                val n = try { s.getInputStream().read(buf) } catch (_: SocketTimeoutException) { 0 }
                if (n < 0) break
                total += n
            } else {
                s.getOutputStream().write(buf); total += buf.size
            }
            meter.update(total, nanos())?.let(onRate)
        }
        return total to (nanos() - start)
    }

    /** Plain TCP sender for iperf2 servers and discard sinks. */
    suspend fun tcpSink(host: String, port: Int, seconds: Int, onRate: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val sockets = CopyOnWriteArrayList<Closeable>()
        closingOnCancel(sockets) {
            connect(host, port, sockets).use { s ->
                val (bytes, ns) = dataPhase(s, seconds, false, onRate, this@withContext)
                Rate.mbps(bytes, ns)
            }
        }
    }

    private fun readState(ctl: Socket): Int {
        val b = ctl.getInputStream().read()
        if (b < 0) throw IOException("iperf_closed")
        return b.toByte().toInt() // signed: 0xFF is ACCESS_DENIED
    }

    /** iperf3 TCP client, one stream. [reverse] = server sends (like -R). Returns the overall Mbit/s measured here. */
    suspend fun iperf(host: String, port: Int, seconds: Int, reverse: Boolean, onRate: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val sockets = CopyOnWriteArrayList<Closeable>()
        closingOnCancel(sockets) {
            val scope = this@withContext
            val ctl = connect(host, port, sockets)
            ctl.use {
                ctl.soTimeout = 5_000
                val cookie = Iperf.cookie()
                ctl.getOutputStream().apply { write(cookie); flush() }
                var data: Socket? = null
                var result = 0.0
                var bytes = 0L; var ns = 1L
                loop@ while (true) {
                    scope.ensureActive()
                    when (readState(ctl)) {
                        Iperf.PARAM_EXCHANGE -> ctl.getOutputStream().apply { write(Iperf.frame(Iperf.params(seconds, reverse))); flush() }
                        Iperf.CREATE_STREAMS -> data = connect(host, port, sockets).also { it.getOutputStream().apply { write(cookie); flush() } }
                        Iperf.TEST_RUNNING -> {
                            val d = data ?: throw IOException("iperf_closed")
                            val r = dataPhase(d, seconds, reverse, onRate, scope)
                            bytes = r.first; ns = r.second
                            result = Rate.mbps(bytes, ns)
                            d.close()
                            break@loop
                        }
                        Iperf.ACCESS_DENIED -> throw IOException("iperf_busy")
                        Iperf.SERVER_ERROR -> throw IOException("iperf_error")
                        else -> Unit // TEST_START and friends
                    }
                }
                // Orderly goodbye so the server is free for the next client; a failure here does not matter any more.
                try {
                    ctl.getOutputStream().apply { write(Iperf.TEST_END); flush() }
                    while (true) {
                        when (readState(ctl)) {
                            Iperf.EXCHANGE_RESULTS -> {
                                ctl.getOutputStream().apply { write(Iperf.frame(Iperf.results(bytes, ns / 1e9))); flush() }
                                val input = DataInputStream(ctl.getInputStream())
                                val header = ByteArray(4).also { input.readFully(it) }
                                input.readFully(ByteArray(Iperf.frameLength(header).coerceIn(0, 1 shl 20)))
                            }
                            Iperf.DISPLAY_RESULTS -> { ctl.getOutputStream().apply { write(Iperf.IPERF_DONE); flush() }; break }
                        }
                    }
                } catch (_: IOException) {}
                result
            }
        }
    }
}
