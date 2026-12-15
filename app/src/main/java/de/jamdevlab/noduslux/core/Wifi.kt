package de.jamdevlab.noduslux.core

enum class Band(val label: String) { GHZ_2_4("2,4 GHz"), GHZ_5("5 GHz"), GHZ_6("6 GHz") }

enum class Security(val label: String) { OPEN("Open"), OWE("OWE"), WEP("WEP"), WPA("WPA"), WPA2("WPA2"), WPA3("WPA3"), WPA2_WPA3("WPA2/3") }

/** One access point from a Wi-Fi scan; [centerMhz] is the middle of the whole channel width. */
data class WifiNet(
    val ssid: String?,
    val bssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    val centerMhz: Int,
    val widthMhz: Int,
    val security: Security,
    /** How old this scan result is; cached results of a throttled scan can be minutes old. */
    val ageMs: Long = 0,
    /** Fast-roaming support from the beacon; null when Android does not tell (before API 30). */
    val roaming: RoamingSupport? = null,
) {
    val band: Band? get() = bandOf(frequencyMhz)
    val channel: Int? get() = channelOfFrequency(frequencyMhz)
}

fun bandOf(mhz: Int): Band? = when (mhz) {
    in 2400..2500 -> Band.GHZ_2_4
    in 4900..5900 -> Band.GHZ_5
    in 5925..7125 -> Band.GHZ_6
    else -> null
}

fun channelOfFrequency(mhz: Int): Int? = when (mhz) {
    2484 -> 14
    in 2412..2472 -> (mhz - 2407) / 5
    in 5160..5885 -> (mhz - 5000) / 5
    5935 -> 2 // the one 6 GHz channel outside the 5 MHz grid
    in 5955..7115 -> (mhz - 5950) / 5
    else -> null
}

fun frequencyOfChannel(channel: Int, band: Band): Int = when (band) {
    Band.GHZ_2_4 -> if (channel == 14) 2484 else 2407 + channel * 5
    Band.GHZ_5 -> 5000 + channel * 5
    Band.GHZ_6 -> if (channel == 2) 5935 else 5950 + channel * 5
}

/** Networks on one primary channel. */
data class ChannelSummary(val channel: Int, val count: Int, val strongest: Int?)

/** One entry per channel of [band] that has networks or is in [alsoShow] (e.g. the recommended one), sorted by channel. */
fun channelSummary(band: Band, nets: List<WifiNet>, alsoShow: Collection<Int> = emptyList()): List<ChannelSummary> {
    val byChannel = nets.filter { it.band == band }.groupBy { it.channel }
    val channels = (byChannel.keys.filterNotNull() + alsoShow).toSortedSet()
    return channels.map { ch -> byChannel[ch].orEmpty().let { ChannelSummary(ch, it.size, it.maxOfOrNull { n -> n.rssi }) } }
}

/** 20 MHz channel numbers worth an axis label, in order. */
fun channelTicks(band: Band): List<Int> = when (band) {
    Band.GHZ_2_4 -> (1..14).toList()
    Band.GHZ_5 -> (36..64 step 4) + (68..96 step 4) + (100..144 step 4) + (149..177 step 4)
    Band.GHZ_6 -> (1..233 step 4).toList()
}.toList()

/**
 * Visible frequency span (MHz) of the channel graph: the whole 2.4 GHz band, but for 5 and 6 GHz only the part with
 * networks (at least 100 MHz), because the bands are 700 and 1200 MHz wide and the rest would be empty.
 */
fun chartRange(band: Band, nets: List<WifiNet>): Pair<Float, Float> {
    val own = nets.filter { it.band == band }
    var lo = own.minOfOrNull { it.centerMhz - it.widthMhz / 2 }?.toFloat()
    var hi = own.maxOfOrNull { it.centerMhz + it.widthMhz / 2 }?.toFloat()
    if (band == Band.GHZ_2_4) return minOf(lo ?: 2402f, 2402f) - 2 to maxOf(hi ?: 2482f, 2482f) + 2
    if (lo == null || hi == null) { lo = if (band == Band.GHZ_5) 5170f else 5945f; hi = lo + 160f }
    lo -= 10f; hi += 10f
    if (hi - lo < 100f) { val mid = (lo + hi) / 2; lo = mid - 50f; hi = mid + 50f }
    return lo to hi
}

object WifiAnalysis {

    /** Reads the capability string of a scan result, e.g. "[WPA2-PSK-CCMP][RSN-SAE-CCMP][ESS]". */
    fun securityOf(capabilities: String): Security {
        val c = capabilities.uppercase()
        val sae = "SAE" in c
        val psk = "PSK" in c || "EAP" in c
        return when {
            sae && psk -> Security.WPA2_WPA3
            sae || "EAP_SUITE_B" in c -> Security.WPA3
            // OWE (Enhanced Open) also shows up as "RSN-OWE", so it must be checked before WPA2.
            "OWE" in c -> Security.OWE
            "RSN" in c || "WPA2" in c -> Security.WPA2
            "WPA" in c -> Security.WPA
            "WEP" in c -> Security.WEP
            else -> Security.OPEN
        }
    }

    /** Channels worth recommending: non-overlapping on 2.4 GHz, non-DFS on 5 GHz (no radar wait). */
    val CANDIDATES = mapOf(
        Band.GHZ_2_4 to listOf(1, 6, 11),
        Band.GHZ_5 to listOf(36, 40, 44, 48, 149, 153, 157, 161),
        // 6 GHz has no tip: the band is empty in most homes and every 20 MHz channel is free of DFS.
    )

    /**
     * Interference score of a 20 MHz channel: stronger networks overlapping it count more.
     * Weight is linear in dB above -95 dBm, a simple, explainable proxy for airtime competition.
     */
    fun score(channel: Int, band: Band, nets: List<WifiNet>, ownBssid: String? = null): Double {
        val f = frequencyOfChannel(channel, band)
        return nets.filter { it.band == band && it.bssid != ownBssid }.sumOf { n ->
            val half = n.widthMhz.coerceAtLeast(20) / 2
            val overlaps = n.centerMhz - half < f + 10 && n.centerMhz + half > f - 10
            if (overlaps) (n.rssi + 95).coerceAtLeast(0).toDouble() else 0.0
        }
    }

    /** The candidate channel with the least interference, or null without candidates for [band]. */
    fun recommend(band: Band, nets: List<WifiNet>, ownBssid: String? = null): Int? =
        CANDIDATES[band]?.minByOrNull { score(it, band, nets, ownBssid) }
}
