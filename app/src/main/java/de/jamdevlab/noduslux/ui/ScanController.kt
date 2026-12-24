package de.jamdevlab.noduslux.ui

import kotlinx.coroutines.isActive
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import de.jamdevlab.noduslux.core.DeviceEvidence
import de.jamdevlab.noduslux.core.DeviceProfile
import de.jamdevlab.noduslux.core.DeviceType
import de.jamdevlab.noduslux.core.DeviceTypes
import de.jamdevlab.noduslux.core.HostInfo
import de.jamdevlab.noduslux.core.DeviceProbes
import de.jamdevlab.noduslux.core.KnownDevice
import de.jamdevlab.noduslux.core.ProbeLine
import de.jamdevlab.noduslux.net.DeviceQuery
import de.jamdevlab.noduslux.core.LanNames
import de.jamdevlab.noduslux.core.ScanHit
import de.jamdevlab.noduslux.net.LanEnrich
import de.jamdevlab.noduslux.core.DeviceView
import de.jamdevlab.noduslux.core.Ipv4
import de.jamdevlab.noduslux.core.PortState
import de.jamdevlab.noduslux.core.Ports
import de.jamdevlab.noduslux.core.Subnet
import de.jamdevlab.noduslux.data.ProfileStore
import de.jamdevlab.noduslux.net.NetworkSnapshot
import de.jamdevlab.noduslux.net.Probes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

class ScanController(
    private val scope: CoroutineScope,
    private val profiles: ProfileStore,
    private val enrich: LanEnrich? = null,
) : Stoppable {
    var devices by mutableStateOf<List<DeviceView>>(emptyList())
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
    var error by mutableStateOf<String?>(null)
    var networkKey by mutableStateOf<String?>(null)
        private set
    var lastScan by mutableStateOf<Long?>(null)
    var running by mutableStateOf(false)
        private set
    /** True while names and services are being looked up after the sweep. */
    var resolving by mutableStateOf(false)
        private set
    /** Names, MAC, services per IP found in this session (not stored). */
    var info by mutableStateOf<Map<String, HostInfo>>(emptyMap())
    /** The gateway and own IP of the current network, for the type guess. */
    private var gateway: String? = null
    private var self: String? = null
    private var job: Job? = null

    /** Shows the stored devices of the current network, all offline until a scan finds them. */
    fun load(snapshot: NetworkSnapshot) {
        val key = snapshot.profileKey
        gateway = snapshot.gateway; self = snapshot.ipv4
        if (key == networkKey || running) return
        networkKey = key
        lastScan = null
        info = emptyMap()
        devices = key?.let { k ->
            profiles.devices(k).map { DeviceView(it, online = false, isNew = false) }
                .sortedBy { Ipv4.parse(it.device.ip)?.toLong()?.and(0xFFFFFFFFL) }
        }.orEmpty()
    }

    fun start(snapshot: NetworkSnapshot) {
        val subnet = snapshot.subnet
        val key = snapshot.profileKey
        if (subnet == null || key == null) { error = "no_network"; return }
        // A /22 has 1022 hosts; larger networks would take minutes without the ARP table.
        val scanNet = if (subnet.prefix < 22) Subnet(subnet.address, 24) else subnet
        stop()
        gateway = snapshot.gateway; self = snapshot.ipv4
        error = null; running = true; progress = 0 to scanNet.hostCount.toInt()
        job = scope.launch {
            try {
                val known = profiles.devices(key)
                val now = System.currentTimeMillis()
                // Found devices go online in the list while the sweep runs; stored only once it is done.
                val live = mutableListOf<ScanHit>()
                val hits = Probes.scanSubnet(
                    scanNet,
                    onHit = { live += it; devices = DeviceProfile.merge(known, live.toList(), now) },
                ) { done, total -> progress = done to total }
                val merged = DeviceProfile.merge(known, hits, now)
                devices = merged
                lastScan = now
                profiles.save(key, merged.map { it.device })
                progress = null
                // The list is already usable; names and services fill in while this runs.
                resolving = true
                try { enrich?.run(hits.map { it.ip }, ::onInfo) } finally { resolving = false }
                profiles.save(key, devices.map { it.device })
            } catch (e: java.io.IOException) {
                error = "save_failed"
            } catch (e: IllegalStateException) {
                error = "save_failed"
            } finally {
                if (isActive) { running = false; progress = null }
            }
        }
    }

    /** Looks up one host on the device page; ends by itself and stops when the page is left. */
    suspend fun discover(ip: String) {
        if (running || resolving || enrich == null) return
        resolving = true
        try {
            enrich.run(listOf(ip), ::onInfo)
            networkKey?.let { profiles.save(it, devices.map { d -> d.device }) }
        } catch (_: java.io.IOException) {
        } finally { resolving = false }
    }

    private fun onInfo(ip: String, change: (HostInfo) -> HostInfo) {
        val new = change(info[ip] ?: HostInfo())
        info = info + (ip to new)
        devices = devices.map { if (it.device.ip == ip) it.copy(device = applyInfo(it.device, new)) else it }
    }

    /** The best name wins unless the user typed one; MAC and guessed type are kept for offline rows. */
    private fun applyInfo(d: KnownDevice, h: HostInfo): KnownDevice {
        val name = LanNames.best(h.allNames, d.ip) ?: d.name
        val kind = DeviceTypes.guess(
            DeviceEvidence(
                name = name, vendor = h.vendor, mdnsTypes = h.mdns.map { it.type }, ssdpTypes = h.upnpTypes + listOfNotNull(h.upnp?.deviceType),
                ssdpText = listOfNotNull(h.upnp?.friendlyName, h.upnp?.manufacturer, h.upnp?.modelName).joinToString(" ").ifEmpty { null },
                ports = d.openPorts, isGateway = d.ip == gateway, isSelf = d.ip == self,
            ),
        ).key
        return d.copy(name = name, mac = h.mac ?: d.mac, kind = kind)
    }

    private fun update(ip: String, change: (KnownDevice) -> KnownDevice) {
        devices = devices.map { if (it.device.ip == ip) it.copy(device = change(it.device)) else it }
        networkKey?.let { k -> runCatching { profiles.save(k, devices.map { it.device }) } }
    }

    /** The edit dialog: empty name or note clears it, null type means automatic. */
    fun edit(ip: String, name: String, type: DeviceType?, note: String) = update(ip) {
        it.copy(userName = name.trim().ifEmpty { null }, kindOverride = type?.key, note = note.trim().take(DeviceProfile.NOTE_MAX).ifEmpty { null })
    }

    /** Extra facts per IP from "query more" (not stored), and the host being queried right now. */
    var details by mutableStateOf<Map<String, List<ProbeLine>>>(emptyMap())
        internal set
    var querying by mutableStateOf<String?>(null)
        private set
    private var queryJob: Job? = null

    /** Runs only on the user's tap, against this one host; ends by itself or when the page is left. */
    fun query(ip: String, type: DeviceType) {
        if (querying != null) return
        val ports = devices.firstOrNull { it.device.ip == ip }?.device?.openPorts.orEmpty()
        val host = info[ip]
        val plan = DeviceProbes.plan(ports, host, devices.firstOrNull { it.device.ip == ip }?.device?.displayName, type)
        details = details - ip
        querying = ip
        queryJob = scope.launch {
            try {
                DeviceQuery.run(ip, ports, host, plan) { lines -> details = details + (ip to (details[ip].orEmpty() + lines)) }
            } finally { querying = null; if (details[ip] == null) details = details + (ip to emptyList()) }
        }
    }

    /** Ports scanned from the device page on the user's tap; replaces the stored open ports. */
    var portScan by mutableStateOf<String?>(null)
        private set

    fun scanPorts(ip: String) {
        if (portScan != null) return
        portScan = ip
        scope.launch {
            try {
                val open = mutableListOf<Int>()
                Probes.scanPorts(java.net.InetAddress.getByName(ip), Ports.COMMON.keys.toList(), 600).collect { (p, s) -> if (s == PortState.OPEN) open += p }
                update(ip) { it.copy(openPorts = open.sorted()) }
                onInfo(ip) { it }
            } catch (_: java.io.IOException) {
            } finally { portScan = null }
        }
    }

    fun forget() {
        networkKey?.let(profiles::forget)
        devices = emptyList()
        info = emptyMap()
    }

    override fun stop() { job?.cancel(); job = null; queryJob?.cancel(); queryJob = null; running = false; progress = null; resolving = false }
}
