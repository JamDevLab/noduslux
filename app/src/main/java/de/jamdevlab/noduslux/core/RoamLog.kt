package de.jamdevlab.noduslux.core

/** One reading of the current Wi-Fi connection; [bssid] is null while the phone is not connected. */
data class RoamSample(val timeMs: Long, val bssid: String?, val rssi: Int?, val linkMbps: Int? = null, val frequencyMhz: Int? = null)

/**
 * A BSSID change. [gapMs] is the time without a connection between the last sample on [from] and the first on [to];
 * 0 when the next sample already showed the new access point.
 */
data class RoamEvent(val timeMs: Long, val from: String, val to: String, val rssiBefore: Int?, val rssiAfter: Int?, val gapMs: Long)

/** Collects samples and turns BSSID changes into roaming events. Pure logic, the controller feeds it once a second. */
class RoamLog(private val maxSamples: Int = MAX_SAMPLES) {
    private val _samples = ArrayList<RoamSample>()
    private val _events = ArrayList<RoamEvent>()
    private var last: RoamSample? = null
    private var disconnected = false

    val samples: List<RoamSample> get() = _samples
    val events: List<RoamEvent> get() = _events

    fun add(s: RoamSample) {
        if (_samples.size >= maxSamples) _samples.removeAt(0)
        _samples += s
        if (s.bssid == null) { if (last != null) disconnected = true; return }
        val prev = last
        if (prev != null && prev.bssid != s.bssid) {
            _events += RoamEvent(s.timeMs, prev.bssid!!, s.bssid, prev.rssi, s.rssi, if (disconnected) s.timeMs - prev.timeMs else 0)
        }
        last = s; disconnected = false
    }

    /** BSSIDs in order of first appearance; the chart and legend use the index for letter and line style. */
    fun bssids(): List<String> = _samples.mapNotNull { it.bssid }.distinct()

    companion object {
        /** 30 minutes at one sample per second. */
        const val MAX_SAMPLES = 1800
        const val NO_BSSID = "02:00:00:00:00:00"
    }
}

object RoamNames {
    /** "Heimnetz 5 GHz" from the latest scan, or null if the BSSID was not seen. */
    fun name(bssid: String, nets: List<WifiNet>): String? =
        nets.firstOrNull { it.bssid.equals(bssid, ignoreCase = true) }?.let { n -> listOfNotNull(n.ssid, n.band?.label).joinToString(" ").ifBlank { null } }

    /** Last two octets, enough to tell nodes of one network apart. */
    fun tail(bssid: String) = bssid.takeLast(5)
}
