package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.DnsBench
import de.jamdevlab.noduslux.core.Iperf
import de.jamdevlab.noduslux.core.ResolverStat
import de.jamdevlab.noduslux.core.SpeedProvider
import de.jamdevlab.noduslux.core.SpeedProviders
import de.jamdevlab.noduslux.core.TraceInfo
import de.jamdevlab.noduslux.core.WhoisParse
import de.jamdevlab.noduslux.core.isValidHost
import de.jamdevlab.noduslux.net.LatencyResult
import de.jamdevlab.noduslux.net.NetProbes
import de.jamdevlab.noduslux.net.WhoisResult
import kotlinx.coroutines.CoroutineScope
import kotlin.random.Random

const val TEST_SECONDS = 10

class WhoisController(scope: CoroutineScope) : JobController(scope) {
    var query by mutableStateOf("")
    var result by mutableStateOf<WhoisResult?>(null)

    fun start() {
        val q = query.trim()
        if (!isValidHost(q)) { error = "invalid_host"; return }
        result = null
        begin { result = NetProbes.whois(q, WhoisParse::referral) }
    }
}

class PublicIpController(scope: CoroutineScope) : JobController(scope) {
    var v4 by mutableStateOf<TraceInfo?>(null)
    var v6 by mutableStateOf<TraceInfo?>(null)
    /** True once both lookups are over, so "not reachable" is not shown while they run. */
    var done by mutableStateOf(false)

    fun start() {
        v4 = null; v6 = null; done = false
        begin {
            v4 = NetProbes.publicIp(ipv6 = false)
            v6 = NetProbes.publicIp(ipv6 = true)
            done = true
        }
    }
}

class DnsBenchController(scope: CoroutineScope, private val systemServers: () -> List<String>) : JobController(scope) {
    var stats by mutableStateOf<List<ResolverStat>>(emptyList())
    var step by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)

    fun start() {
        stats = emptyList(); step = 0
        val resolvers = DnsBench.resolvers(systemServers(), SYSTEM)
        total = resolvers.size
        begin {
            for ((name, address) in resolvers) {
                val fixed = mutableListOf<Double>(); val random = mutableListOf<Double>(); var failures = 0
                // The random label cannot be cached anywhere, so it measures the full lookup path.
                val names = DnsBench.DOMAINS.map { it to false } + List(2) { "${Random.nextLong().toULong().toString(36)}.example.com" to true }
                for ((domain, uncached) in names) {
                    val ms = NetProbes.dnsQuery(address, domain)
                    when { ms == null -> failures++; uncached -> random += ms; else -> fixed += ms }
                }
                stats = DnsBench.sort(stats + ResolverStat(name, address, fixed, random, failures))
                step++
            }
        }
    }

    companion object { const val SYSTEM = "system" }
}

enum class SpeedPhase { LATENCY, DOWNLOAD, UPLOAD }

class SpeedController(
    scope: CoroutineScope,
    initialProvider: String = SpeedProviders.DEFAULT.id,
    private val onProvider: (String) -> Unit = {},
) : JobController(scope) {
    var provider by mutableStateOf(SpeedProviders.byId(initialProvider))
        private set
    /** The provider list is open. */
    var choosing by mutableStateOf(false)
    var phase by mutableStateOf<SpeedPhase?>(null)
    var live by mutableDoubleStateOf(0.0)
    var latency by mutableStateOf<LatencyResult?>(null)
    var down by mutableStateOf<Double?>(null)
    var up by mutableStateOf<Double?>(null)

    fun select(p: SpeedProvider) {
        if (running) return
        provider = p; choosing = false
        latency = null; down = null; up = null
        onProvider(p.id)
    }

    fun start() {
        latency = null; down = null; up = null; live = 0.0; choosing = false
        val p = provider
        begin {
            try {
                phase = SpeedPhase.LATENCY
                latency = NetProbes.latency(p)
                phase = SpeedPhase.DOWNLOAD
                down = NetProbes.download(p, TEST_SECONDS) { live = it }
                if (p.hasUpload) {
                    phase = SpeedPhase.UPLOAD
                    up = NetProbes.upload(p, TEST_SECONDS) { live = it }
                }
            } finally { phase = null }
        }
    }
}

enum class IperfMode(val defaultPort: Int) { UPLOAD(Iperf.DEFAULT_PORT), DOWNLOAD(Iperf.DEFAULT_PORT), SINK(Iperf.SINK_PORT) }

class IperfController(scope: CoroutineScope) : JobController(scope) {
    var host by mutableStateOf("")
    var port by mutableStateOf(Iperf.DEFAULT_PORT.toString())
    var mode by mutableStateOf(IperfMode.UPLOAD)
        private set
    /** Mbit/s, one entry per second. */
    var samples by mutableStateOf<List<Double>>(emptyList())
    var result by mutableStateOf<Double?>(null)

    /** Switching between iperf3 and the sink also switches the port, unless the user typed their own. */
    fun select(m: IperfMode) {
        if (port == mode.defaultPort.toString()) port = m.defaultPort.toString()
        mode = m
    }

    fun start() {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        val p = port.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: run { error = "invalid_port"; return }
        samples = emptyList(); result = null
        val onRate: (Double) -> Unit = { samples = samples + it }
        begin {
            result = if (mode == IperfMode.SINK) NetProbes.tcpSink(target, p, TEST_SECONDS, onRate)
            else NetProbes.iperf(target, p, TEST_SECONDS, reverse = mode == IperfMode.DOWNLOAD, onRate)
        }
    }
}
