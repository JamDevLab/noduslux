package de.jamdevlab.noduslux.core

/** One scale for every measurement, shown as primary / warning / error / grey in the UI. */
enum class Quality { GOOD, FAIR, POOR, UNKNOWN }

/**
 * Rates measurements on the shared good / fair / poor scale.
 * Thresholds are common rules of thumb for diagnosis, not standards; they are inclusive on the "better" side.
 */
object QualityScale {

    /** Wi-Fi signal (RSSI). >= -60 dBm good, >= -75 dBm fair. */
    fun wifiRssi(dbm: Int?): Quality = higherIsBetter(dbm?.toDouble(), good = -60.0, fair = -75.0, valid = -120.0..0.0)

    /** LTE/NR signal (RSRP). >= -90 dBm good, >= -105 dBm fair. */
    fun cellRsrp(dbm: Int?): Quality = higherIsBetter(dbm?.toDouble(), good = -90.0, fair = -105.0, valid = -156.0..-31.0)

    /** LTE/NR signal quality (RSRQ). >= -10 dB good, >= -15 dB fair. */
    fun cellRsrq(db: Int?): Quality = higherIsBetter(db?.toDouble(), good = -10.0, fair = -15.0, valid = -43.0..20.0)

    /** LTE/NR signal to noise (SINR). >= 13 dB good, >= 0 dB fair. */
    fun cellSinr(db: Int?): Quality = higherIsBetter(db?.toDouble(), good = 13.0, fair = 0.0, valid = -23.0..40.0)

    /** Round-trip time. <= 50 ms good, <= 150 ms fair. */
    fun latencyMs(ms: Double?): Quality = lowerIsBetter(ms, good = 50.0, fair = 150.0, valid = 0.0..Double.MAX_VALUE)

    /** Packet loss in percent. 0 % good, <= 5 % fair. */
    fun packetLossPercent(percent: Double?): Quality = lowerIsBetter(percent, good = 0.0, fair = 5.0, valid = 0.0..100.0)

    /** Channel utilization in percent. <= 40 % good, <= 70 % fair. */
    fun channelUtilizationPercent(percent: Double?): Quality = lowerIsBetter(percent, good = 40.0, fair = 70.0, valid = 0.0..100.0)

    /** Absolute clock offset against an NTP server. <= 100 ms good, <= 1000 ms fair (TLS, Kerberos and TOTP start to fail beyond that). */
    fun clockOffsetMs(absMs: Double?): Quality = lowerIsBetter(absMs, good = 100.0, fair = 1000.0, valid = 0.0..Double.MAX_VALUE)

    private fun higherIsBetter(value: Double?, good: Double, fair: Double, valid: ClosedFloatingPointRange<Double>): Quality = when {
        value == null || value.isNaN() || value !in valid -> Quality.UNKNOWN
        value >= good -> Quality.GOOD
        value >= fair -> Quality.FAIR
        else -> Quality.POOR
    }

    private fun lowerIsBetter(value: Double?, good: Double, fair: Double, valid: ClosedFloatingPointRange<Double>): Quality = when {
        value == null || value.isNaN() || value !in valid -> Quality.UNKNOWN
        value <= good -> Quality.GOOD
        value <= fair -> Quality.FAIR
        else -> Quality.POOR
    }
}
