package de.jamdevlab.noduslux.ui

import kotlinx.coroutines.isActive
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import de.jamdevlab.noduslux.core.Ipv4
import de.jamdevlab.noduslux.core.PingParser
import de.jamdevlab.noduslux.core.PingStats
import de.jamdevlab.noduslux.core.PortState
import de.jamdevlab.noduslux.core.Ports
import de.jamdevlab.noduslux.core.TraceHop
import de.jamdevlab.noduslux.core.WakeOnLan
import de.jamdevlab.noduslux.core.WolTarget
import de.jamdevlab.noduslux.core.WolTargets
import de.jamdevlab.noduslux.core.isValidHost
import de.jamdevlab.noduslux.data.WolStore
import de.jamdevlab.noduslux.net.Probes
import de.jamdevlab.noduslux.net.AsnLookup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.net.Inet4Address

class PingController(private val scope: CoroutineScope) : Stoppable {
    var host by mutableStateOf("")
    var count by mutableIntStateOf(10)
    var stats by mutableStateOf(PingStats())
    var resolved by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        stop()
        stats = PingStats(); resolved = null; error = null; running = true
        job = scope.launch {
            var maxSeq = 0
            try {
                Probes.ping(target, count).collect { line ->
                    PingParser.resolvedAddress(line)?.let { resolved = it }
                    PingParser.reply(line)?.let { r ->
                        maxSeq = maxOf(maxSeq, r.seq)
                        stats = PingStats(stats.replies + r, maxSeq)
                    }
                    PingParser.noAnswer(line)?.let { seq ->
                        maxSeq = maxOf(maxSeq, seq)
                        stats = stats.copy(sent = maxSeq)
                    }
                    PingParser.summary(line)?.let { s -> stats = stats.copy(sent = s.transmitted) }
                    if ("unknown host" in line || "Name or service not known" in line) error = "unknown_host"
                }
            } catch (e: java.io.IOException) {
                error = e.message ?: "error"
            } finally {
                if (isActive) running = false // after stop() a new run may already own the flag
            }
        }
    }

    override fun stop() { job?.cancel(); job = null; running = false }
}

/** [dnsServers]: where the AS lookups of the hops are asked (the system's own servers). */
class TraceController(private val scope: CoroutineScope, private val dnsServers: () -> List<String> = { emptyList() }) : Stoppable {
    var host by mutableStateOf("")
    var hops by mutableStateOf<List<TraceHop>>(emptyList())
    /** null while running or before the first run. */
    var reached by mutableStateOf<Boolean?>(null)
    var error by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        stop()
        hops = emptyList(); reached = null; error = null; running = true
        job = scope.launch {
            try {
                val asn = AsnLookup(dnsServers())
                val address = Probes.resolve(target).first { it is java.net.Inet4Address }
                for (ttl in 1..MAX_HOPS) {
                    val (ip, hit) = Probes.traceHop(address.hostAddress!!, ttl)
                    // Routers answer the TTL probe without a time, so each one gets its own ping.
                    val ms = ip?.let { Probes.ping(it, 1).mapNotNull { l -> PingParser.reply(l) }.firstOrNull()?.timeMs }
                    hops = hops + TraceHop(ttl, ip, ms, asn = ip?.let { asn.lookup(it) })
                    if (hit) break
                }
                reached = hops.lastOrNull()?.ip == address.hostAddress
                hops = hops.map { h -> h.copy(name = h.ip?.let { Probes.reverseName(java.net.InetAddress.getByName(it)) }) }
            } catch (_: java.net.UnknownHostException) {
                error = "unknown_host"
            } catch (_: NoSuchElementException) {
                error = "unknown_host"
            } finally {
                if (isActive) running = false // after stop() a new run may already own the flag
            }
        }
    }

    override fun stop() { job?.cancel(); job = null; running = false }

    private companion object { const val MAX_HOPS = 30 }
}

class PortController(private val scope: CoroutineScope) : Stoppable {
    var host by mutableStateOf("")
    var spec by mutableStateOf(Ports.COMMON.keys.joinToString(","))
    var results by mutableStateOf<List<Pair<Int, PortState>>>(emptyList())
    var progress by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        val target = host.trim()
        val ports = Ports.parseSpec(spec)
        if (!isValidHost(target)) { error = "invalid_host"; return }
        if (ports == null) { error = "invalid_ports"; return }
        stop()
        results = emptyList(); progress = 0f; error = null; running = true
        job = scope.launch {
            try {
                val address = Probes.resolve(target).first()
                var done = 0
                Probes.scanPorts(address, ports).collect { r ->
                    done++
                    progress = done.toFloat() / ports.size
                    if (r.second == PortState.OPEN) results = (results + r).sortedBy { it.first }
                }
            } catch (e: java.net.UnknownHostException) {
                error = "unknown_host"
            } finally {
                if (isActive) running = false // after stop() a new run may already own the flag
            }
        }
    }

    override fun stop() { job?.cancel(); job = null; running = false }
}

data class DnsResult(val addresses: List<String>, val reverse: Map<String, String?>, val ms: Long)

class DnsController(private val scope: CoroutineScope) : Stoppable {
    var query by mutableStateOf("")
    var result by mutableStateOf<DnsResult?>(null)
    var error by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        val q = query.trim()
        if (!isValidHost(q)) { error = "invalid_host"; return }
        stop()
        result = null; error = null; running = true
        job = scope.launch {
            try {
                val t0 = System.nanoTime()
                val addresses = Probes.resolve(q)
                val ms = (System.nanoTime() - t0) / 1_000_000
                // Sort IPv4 first: that is what most people look for.
                val sorted = addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
                val reverse = sorted.associate { it.hostAddress!! to Probes.reverseName(it) }
                result = DnsResult(sorted.map { it.hostAddress!! }, reverse, ms)
            } catch (e: java.net.UnknownHostException) {
                error = "unknown_host"
            } finally {
                if (isActive) running = false // after stop() a new run may already own the flag
            }
        }
    }

    override fun stop() { job?.cancel(); job = null; running = false }
}

class WolController(private val scope: CoroutineScope, private val store: WolStore? = null) : Stoppable {
    var name by mutableStateOf("")
    var mac by mutableStateOf("")
    var broadcast by mutableStateOf("255.255.255.255")
    var port by mutableStateOf("9")
    var status by mutableStateOf<String?>(null)
    var targets by mutableStateOf(store?.load().orEmpty())
        internal set
    /** MAC of the saved entry being edited; saving replaces it. */
    private var editing: String? = null

    /** Sends to the form values. */
    fun send() {
        val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: run { status = "invalid_port"; return }
        wake(mac, broadcast, p)
    }

    /** One tap on a saved target: its own broadcast/port, else the form values. */
    fun wake(t: WolTarget) = wake(t.mac, t.broadcast ?: broadcast, t.port ?: port.toIntOrNull() ?: 9)

    private fun wake(macText: String, bc: String, p: Int) {
        val bytes = WakeOnLan.parseMac(macText) ?: run { status = "invalid_mac"; return }
        if (Ipv4.parse(bc) == null) { status = "invalid_broadcast"; return }
        scope.launch {
            status = runCatching { Probes.sendWakeOnLan(WakeOnLan.magicPacket(bytes), bc.trim(), p) }
                .fold({ "sent" }, { it.message ?: "error" })
        }
    }

    /** Saves the form (name, MAC, broadcast, port) as a target; same MAC replaces the old entry. */
    fun save() {
        val key = WolTargets.key(mac) ?: run { status = "invalid_mac"; return }
        val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: run { status = "invalid_port"; return }
        if (Ipv4.parse(broadcast) == null) { status = "invalid_broadcast"; return }
        persist(WolTargets.upsert(targets, WolTarget(name.trim().ifEmpty { key }, key, broadcast.trim(), p), editing))
        editing = null; name = ""
    }

    fun edit(t: WolTarget) {
        name = t.name; mac = t.mac; t.broadcast?.let { broadcast = it }; t.port?.let { port = it.toString() }
        editing = t.mac; status = null
    }

    fun delete(t: WolTarget) = persist(WolTargets.remove(targets, t.mac))

    private fun persist(list: List<WolTarget>) {
        targets = list
        status = if (store?.save(list) == false) "save_failed" else null
    }

    override fun stop() = Unit
}
