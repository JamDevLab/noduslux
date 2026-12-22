package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.PortState
import de.jamdevlab.noduslux.core.TraceParser
import de.jamdevlab.noduslux.core.ScanHit
import de.jamdevlab.noduslux.core.Subnet
import de.jamdevlab.noduslux.core.Ipv4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.coroutines.coroutineContext

/** Network actions started by the user. Everything stops when the calling coroutine is cancelled. */
object Probes {

    /**
     * Streams the output lines of the system `ping` (no raw ICMP without root).
     * `-O` reports requests without reply, so the loss is visible while it runs.
     */
    fun ping(host: String, count: Int): Flow<String> = flow {
        // count <= 0: runs until the screen stops it (the flow is cancelled when the user leaves).
        val args = listOf("/system/bin/ping") + (if (count > 0) listOf("-c", count.toString()) else emptyList()) + listOf("-O", "-W", "2", host)
        val process = ProcessBuilder(args)
            .redirectErrorStream(true)
            .start()
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    coroutineContext.ensureActive()
                    emit(line)
                }
            }
        } finally {
            process.destroy()
        }
    }.flowOn(Dispatchers.IO)

    suspend fun tcp(host: InetAddress, port: Int, timeoutMs: Int): PortState = withContext(Dispatchers.IO) { tcpBlocking(host, port, timeoutMs) }

    private fun tcpBlocking(host: InetAddress, port: Int, timeoutMs: Int): PortState =
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            PortState.OPEN
        } catch (_: ConnectException) {
            // "Connection refused": the host answered, the port is closed.
            PortState.CLOSED
        } catch (_: SocketTimeoutException) {
            PortState.FILTERED
        } catch (_: IOException) {
            PortState.FILTERED
        }

    fun scanPorts(host: InetAddress, ports: List<Int>, timeoutMs: Int = 700): Flow<Pair<Int, PortState>> = flow {
        coroutineScope {
            ports.chunked(256).forEach { chunk ->
                chunk.map { port -> async(scanIo) { port to tcpBlocking(host, port, timeoutMs) } }
                    .awaitAll()
                    .forEach { emit(it) }
            }
        }
    }

    suspend fun resolve(host: String): List<InetAddress> = withContext(Dispatchers.IO) {
        InetAddress.getAllByName(host).toList()
    }

    /** One traceroute step: a single ping with [ttl]; the address that answered and whether it was the target. */
    suspend fun traceHop(address: String, ttl: Int): Pair<String?, Boolean> = withContext(Dispatchers.IO) {
        val process = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "1", "-t", ttl.toString(), address)
            .redirectErrorStream(true).start()
        try {
            val lines = process.inputStream.bufferedReader().readLines()
            Pair(lines.firstNotNullOfOrNull(TraceParser::hop), lines.any(TraceParser::reached))
        } finally {
            process.destroy()
        }
    }

    /** Reverse DNS name, or null when the resolver only echoes the address. */
    suspend fun reverseName(address: InetAddress): String? = withContext(Dispatchers.IO) {
        runCatching { address.canonicalHostName }.getOrNull()?.takeIf { it != address.hostAddress }
    }

    suspend fun sendWakeOnLan(packet: ByteArray, broadcast: String, port: Int) = withContext(Dispatchers.IO) {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            val target = InetAddress.getByName(broadcast)
            // Sent three times: UDP has no delivery guarantee and the packet is harmless.
            repeat(3) { socket.send(DatagramPacket(packet, packet.size, target, port)) }
        }
    }

    private const val SCAN_HOSTS = 32

    /**
     * Dispatchers.IO runs at most 64 blocking calls at once, which would cap a sweep at ~5 hosts in parallel.
     * This view of the IO pool fits every probe of [SCAN_HOSTS] hosts (12 ports + ICMP each).
     */
    private val scanIo = Dispatchers.IO.limitedParallelism(SCAN_HOSTS * 14)

    /** Ports that answer on typical home devices; a refused connection also proves the host exists. */
    private val PROBE_PORTS = listOf(80, 443, 22, 445, 139, 53, 62078, 8080, 554, 9100, 7000, 8008)

    /**
     * Finds hosts in [subnet] without the ARP table (hidden since Android 10):
     * ICMP via isReachable plus TCP probes. Hosts that block both stay invisible.
     */
    suspend fun scanSubnet(
        subnet: Subnet,
        onHit: (ScanHit) -> Unit = {},
        onProgress: (done: Int, total: Int) -> Unit,
    ): List<ScanHit> = coroutineScope {
        val hosts = subnet.hosts().toList()
        val limit = Semaphore(SCAN_HOSTS)
        var done = 0
        hosts.map { ip ->
            async(scanIo) {
                val found = limit.withPermit {
                    val address = InetAddress.getByName(Ipv4.format(ip))
                    val t0 = System.nanoTime()
                    fun elapsed() = ((System.nanoTime() - t0) / 1_000_000).toInt()
                    // ICMP runs next to the TCP probes, so a silent host costs 500 ms instead of 900.
                    val icmp = async { if (runCatching { address.isReachable(500) }.getOrDefault(false)) elapsed() else null }
                    // Each probe notes when it answered; the fastest answer is the device's latency.
                    val states = PROBE_PORTS.map { port -> async { val s = tcpBlocking(address, port, 400); Triple(port, s, elapsed()) } }.awaitAll()
                    val tcpLatency = states.filter { it.second != PortState.FILTERED }.minOfOrNull { it.third }
                    val latency = tcpLatency.also { if (it != null) icmp.cancel() } ?: icmp.await()
                    synchronized(this@coroutineScope) { done++; onProgress(done, hosts.size) }
                    latency?.let { Triple(address, states.filter { it.second == PortState.OPEN }.map { it.first }, it) }
                } ?: return@async null
                // Reverse DNS can hang for seconds; outside the permit it no longer holds up other hosts.
                val (address, open, latency) = found
                ScanHit(address.hostAddress!!, reverseName(address), open, latency).also { synchronized(this@coroutineScope) { onHit(it) } }
            }
        }.awaitAll().filterNotNull()
    }
}
