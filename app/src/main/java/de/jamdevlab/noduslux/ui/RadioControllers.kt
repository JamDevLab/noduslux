package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import de.jamdevlab.noduslux.core.Ble
import de.jamdevlab.noduslux.core.BleDevice
import de.jamdevlab.noduslux.core.BleFilter
import de.jamdevlab.noduslux.core.BleSort
import de.jamdevlab.noduslux.core.isValidHost
import de.jamdevlab.noduslux.net.BleScanner
import de.jamdevlab.noduslux.net.CellReader
import de.jamdevlab.noduslux.net.CellReading
import de.jamdevlab.noduslux.net.VpnReader
import de.jamdevlab.noduslux.net.VpnStatus
import de.jamdevlab.noduslux.net.WifiScanner
import de.jamdevlab.noduslux.core.Band
import de.jamdevlab.noduslux.core.VpnAnalysis
import de.jamdevlab.noduslux.core.WifiNet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

class WifiController(private val scope: CoroutineScope, private val scanner: WifiScanner) : Stoppable {
    var nets by mutableStateOf<List<WifiNet>>(emptyList())
    var ownBssid by mutableStateOf<String?>(null)
    var band by mutableStateOf<Band?>(null)
    var updated by mutableStateOf<Long?>(null)
    /** Analyzer view (channel graph) instead of the list. */
    var analyzer by mutableStateOf(false)
    /** Band of the channel graph; null picks the band of the own network. */
    var chartBand by mutableStateOf<Band?>(null)
    var supportedBands by mutableStateOf(setOf(Band.GHZ_2_4))
    /** System switches that make Android return no results; re-read with every result. */
    var locationOn by mutableStateOf(true)
    var wifiOn by mutableStateOf(true)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        if (running) return
        running = true
        ownBssid = scanner.connectedBssid()
        supportedBands = scanner.supportedBands
        job = scope.launch {
            try {
                scanner.scan().collect { list ->
                    nets = list; updated = System.currentTimeMillis()
                    locationOn = scanner.isLocationOn; wifiOn = scanner.isWifiEnabled
                }
            } catch (e: SecurityException) {
                nets = emptyList()
            } finally {
                running = false
            }
        }
    }

    /** Asks for a fresh scan; Android may answer with cached results when the app is throttled. */
    fun refresh() { stop(); start() }

    override fun stop() { job?.cancel(); job = null; running = false }
}

class BleController(private val scope: CoroutineScope, private val scanner: BleScanner) : Stoppable {
    var devices by mutableStateOf<Map<String, BleDevice>>(emptyMap())
    /** Addresses in display order; see [Ble.stableOrder]. */
    var order by mutableStateOf<List<String>>(emptyList())
    var selected by mutableStateOf<String?>(null)
    var finding by mutableStateOf(false)
    var filter by mutableStateOf(BleFilter())
    var detailsShown by mutableStateOf(false)
    var sort by mutableStateOf(BleSort.SIGNAL)
    /** Smoothed RSSI once a second, newest last, for the sparkline of the selected device. */
    var history by mutableStateOf<Map<String, List<Int>>>(emptyMap())
    /** Timed samples of the last minutes for the signal chart; not snapshot state, the once-a-second [devices] update drives redraws. */
    val rssiHistory = de.jamdevlab.noduslux.core.RssiHistory()
    var error by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        if (running) return
        if (!scanner.isEnabled) { error = "bluetooth_off"; return }
        error = null; running = true
        job = scope.launch {
            val latest = HashMap(devices)
            // Adverts arrive many times a second; the screen updates once a second with smoothed values.
            val ticker = launch { while (true) { kotlinx.coroutines.delay(1_000); publish(latest) } }
            try {
                // Diagnosis, not monitoring: the scan ends by itself after two minutes.
                kotlinx.coroutines.withTimeoutOrNull(120_000) {
                    scanner.scan().collect { d ->
                        val old = latest[d.address]
                        latest[d.address] = d.copy(rssi = Ble.smooth(old?.rssi, d.rssi), intervalMs = old?.let { Ble.interval(it.intervalMs, d.lastSeen - it.lastSeen) })
                    }
                }
            } catch (e: IllegalStateException) {
                error = e.message
            } catch (e: SecurityException) {
                error = "permission"
            } finally {
                ticker.cancel()
                publish(latest)
                running = false
            }
        }
    }

    private fun publish(latest: Map<String, BleDevice>) {
        val now = System.currentTimeMillis()
        // Devices that went quiet a minute ago (or changed their random address) leave the list.
        val fresh = latest.values.filter { now - it.lastSeen < 60_000 || it.address == selected }
        devices = fresh.associate { it.address to it.copy(previousRssi = devices[it.address]?.rssi) }
        order = Ble.stableOrder(order, devices.mapValues { it.value.rssi })
        devices.forEach { (address, d) -> rssiHistory.add(address, now, d.rssi) }
        history = devices.mapValues { (address, d) -> (history[address].orEmpty() + d.rssi).takeLast(60) }
        // The first choice is made once and then kept, so the card does not switch to another device.
        if (selected == null) selected = order.firstOrNull()
    }

    override fun stop() { job?.cancel(); job = null; running = false }
}

class CellController(private val reader: CellReader) : Stoppable {
    var readings by mutableStateOf<List<CellReading>>(emptyList())
    var updated by mutableStateOf<Long?>(null)

    fun refresh() {
        readings = try { reader.read() } catch (e: SecurityException) { emptyList() }
        updated = System.currentTimeMillis()
    }

    override fun stop() = Unit
}

class VpnController(private val scope: CoroutineScope, private val reader: VpnReader) : Stoppable {
    var status by mutableStateOf<VpnStatus?>(null)
    var target by mutableStateOf("")
    /** "route:<prefix>" when the target uses the tunnel, "direct" when not, "invalid" when it cannot be resolved. */
    var targetResult by mutableStateOf<String?>(null)
    fun refresh() { status = reader.read() }

    fun check() {
        val t = target.trim()
        if (!isValidHost(t)) { targetResult = "invalid"; return }
        scope.launch {
            val ip = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { java.net.InetAddress.getByName(t).hostAddress }.getOrNull() }
            targetResult = ip?.let { VpnAnalysis.routeFor(it, status?.routes.orEmpty())?.let { r -> "route:$r" } ?: "direct" } ?: "invalid"
        }
    }
    override fun stop() = Unit
}
