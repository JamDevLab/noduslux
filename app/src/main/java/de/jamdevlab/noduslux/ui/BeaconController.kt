package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.BeaconFrames
import de.jamdevlab.noduslux.net.BeaconAdvertiser
import de.jamdevlab.noduslux.net.BeaconPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class BeaconKindOption(val label: Int) {
    IBEACON(R.string.beacon_ibeacon), EDDYSTONE_UID(R.string.beacon_eddy_uid), EDDYSTONE_URL(R.string.beacon_eddy_url)
}

/** Sends a test beacon after a tap and stops by itself after [minutes], or when the tool is left. */
class BeaconController(private val scope: CoroutineScope, private val advertiser: BeaconAdvertiser) : Stoppable {
    var kind by mutableStateOf(BeaconKindOption.IBEACON)
    var uuid by mutableStateOf("E2C56DB5-DFFB-48D2-B060-D0F5A71096E0") // the well-known sample UUID, not a real deployment
    var major by mutableStateOf("1")
    var minor by mutableStateOf("1")
    var namespace by mutableStateOf("0123456789ABCDEF0123")
    var instance by mutableStateOf("000000000001")
    var url by mutableStateOf("https://example.com")
    /** Calibrated RSSI at 1 m in dBm. */
    var tx by mutableStateOf("-59")
    var minutes by mutableIntStateOf(2)
    var running by mutableStateOf(false)
        private set
    var remainingSec by mutableIntStateOf(0)
        private set
    /** Error key, see the screen: bluetooth_off, unsupported, permission, too_many, invalid_*, failed. */
    var error by mutableStateOf<String?>(null)
    private var job: Job? = null

    fun start() {
        if (running) return
        error = null
        val txValue = tx.trim().toIntOrNull()
        val payload = when (kind) {
            BeaconKindOption.IBEACON -> {
                val mj = major.trim().toIntOrNull(); val mn = minor.trim().toIntOrNull()
                when {
                    BeaconFrames.hex(uuid, 16) == null -> return fail("invalid_uuid")
                    mj == null || mn == null || mj !in 0..0xFFFF || mn !in 0..0xFFFF || txValue == null || txValue !in -128..127 -> return fail("invalid_number")
                    else -> BeaconFrames.ibeacon(uuid, mj, mn, txValue)?.let { BeaconPayload.IBeacon(it) }
                }
            }
            BeaconKindOption.EDDYSTONE_UID ->
                if (txValue == null) return fail("invalid_number")
                else BeaconFrames.eddystoneUid(namespace, instance, txValue)?.let { BeaconPayload.Eddystone(it) } ?: return fail("invalid_namespace")
            BeaconKindOption.EDDYSTONE_URL ->
                if (txValue == null) return fail("invalid_number")
                else BeaconFrames.eddystoneUrl(url.trim(), txValue)?.let { BeaconPayload.Eddystone(it) } ?: return fail("invalid_url")
        } ?: return fail("invalid_number")
        if (!advertiser.isEnabled) return fail("bluetooth_off")
        if (!advertiser.isSupported) return fail("unsupported")
        running = true
        remainingSec = minutes * 60
        advertiser.start(payload) { code ->
            if (code != null) { stop(); error = when (code) { 5 -> "unsupported"; 2 -> "too_many"; -1 -> "permission"; else -> "failed" } }
        }
        job = scope.launch {
            while (remainingSec > 0) { delay(1_000); remainingSec-- }
            stop()
        }
    }

    private fun fail(key: String) { error = key }

    override fun stop() {
        job?.cancel(); job = null
        advertiser.stop()
        running = false; remainingSec = 0
    }
}
