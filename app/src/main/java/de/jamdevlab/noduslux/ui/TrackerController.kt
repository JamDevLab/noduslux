package de.jamdevlab.noduslux.ui

import kotlinx.coroutines.isActive
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.GeoPoint
import de.jamdevlab.noduslux.core.SuspectReason
import de.jamdevlab.noduslux.core.TrackerDetect
import de.jamdevlab.noduslux.core.TrackerInfo
import de.jamdevlab.noduslux.core.TrackerSession
import de.jamdevlab.noduslux.core.RssiSample
import de.jamdevlab.noduslux.net.BleScanner
import de.jamdevlab.noduslux.net.GattClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** What the screen shows for one tracker; a snapshot, so Compose sees changes. */
class TrackerRow(
    val address: String, val info: TrackerInfo, val firstSeen: Long, val lastSeen: Long, val count: Int, val rssi: Int,
    val reasons: Set<SuspectReason>, val samples: List<RssiSample>,
)

enum class SoundState { CONNECTING, SENT, UNSUPPORTED, FAILED }

/**
 * Looks for unwanted trackers while the screen is open (diagnosis only: it stops on leaving and after an hour).
 * Location is read only if the permission is already granted, and only the last known fix; nothing is requested or stored.
 */
class TrackerController(private val scope: CoroutineScope, private val scanner: BleScanner, private val context: Context) : Stoppable {
    private val session = TrackerSession()
    var rows by mutableStateOf<List<TrackerRow>>(emptyList())
    var selected by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var locationUsed by mutableStateOf(false)
    var sound by mutableStateOf<Pair<String, SoundState>?>(null)
    private var job: Job? = null
    private var soundJob: Job? = null
    private var client: GattClient? = null

    fun start() {
        if (running) return
        if (!scanner.isEnabled) { error = "bluetooth_off"; return }
        error = null; running = true
        job = scope.launch {
            var where: GeoPoint? = null
            val ticker = launch { while (true) { where = lastKnown(); locationUsed = where != null; publish(); delay(1_000) } }
            try {
                withTimeoutOrNull(60 * 60_000L) {
                    scanner.scan().collect { d ->
                        val info = TrackerDetect.classify(d.raw) ?: return@collect
                        session.see(d.address, info, System.currentTimeMillis(), d.rssi, where)
                    }
                }
            } catch (e: IllegalStateException) { error = e.message } catch (e: SecurityException) { error = "permission" }
            finally { ticker.cancel(); publish(); if (isActive) running = false }
        }
    }

    private fun publish() {
        rows = session.all().map {
            TrackerRow(it.address, it.info, it.firstSeen, it.lastSeen, it.count, it.rssi, session.suspect(it), session.history.samples(it.address))
        }.sortedWith(compareByDescending<TrackerRow> { it.reasons.isNotEmpty() }.thenByDescending { it.rssi })
    }

    @SuppressLint("MissingPermission") // Checked right above.
    private fun lastKnown(): GeoPoint? {
        val granted = context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return runCatching { listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER).mapNotNull { lm.getLastKnownLocation(it) } }
            .getOrNull().orEmpty().maxByOrNull { it.time }?.let { GeoPoint(it.latitude, it.longitude) }
    }

    /** Connects to a tracker that is away from its owner and sends the non-owner "play sound" command of its protocol. */
    fun playSound(address: String) {
        val row = rows.firstOrNull { it.address == address } ?: return
        val protocol = row.info.sound
        if (protocol == null || !row.info.canPlaySound) { sound = address to SoundState.UNSUPPORTED; return }
        if (sound?.second == SoundState.CONNECTING) return
        soundJob?.cancel(); client?.close()
        sound = address to SoundState.CONNECTING
        val c = GattClient(context, onNotify = { _, _, _ -> }, onLost = {})
        client = c
        soundJob = scope.launch {
            try {
                val services = c.connect(address)
                val service = services.firstOrNull { it.uuid.lowercase().contains(protocol.serviceKey) }
                if (service == null || service.characteristics.none { it.uuid.lowercase() == protocol.characteristic }) { sound = address to SoundState.UNSUPPORTED; return@launch }
                try {
                    c.write(service.uuid, protocol.characteristic, protocol.start, noResponse = false)
                } catch (e: IOException) {
                    // An AirTag drops the link right after it accepts the command.
                    if (protocol != de.jamdevlab.noduslux.core.SoundProtocol.AIRTAG || e.message != "gatt_lost") throw e
                }
                sound = address to SoundState.SENT
                delay(10_000)
            } catch (e: IOException) { sound = address to SoundState.FAILED
            } catch (e: SecurityException) { sound = address to SoundState.FAILED
            } finally { c.close() }
        }
    }

    override fun stop() {
        job?.cancel(); job = null; running = false
        soundJob?.cancel(); soundJob = null; client?.close(); client = null
        sound = null
    }
}
