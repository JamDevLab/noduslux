package de.jamdevlab.noduslux.core

/** One advertising device as the scan reports it; RSSI is already smoothed by the controller. */
class BleDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val company: String?,
    val txPower: Int?,
    val connectable: Boolean,
    val lastSeen: Long,
    val kind: BeaconKind? = null,
    /** RSSI of the advertisement before this one, for the warmer/colder search. */
    val previousRssi: Int? = null,
    val companyId: Int? = null,
    /** Advertised service UUIDs in the canonical lowercase 128-bit form. */
    val serviceUuids: List<String> = emptyList(),
    /** GAP appearance value from the advertisement, if any. */
    val appearance: Int? = null,
    /** Raw advertisement (and scan response) bytes. */
    val raw: ByteArray? = null,
    /** Average time between two advertisements, see [Ble.interval]. */
    val intervalMs: Int? = null,
) {
    /** At 1 m: advertised TX power minus ~41 dB (free space at 1 m), else a typical -59 dBm. */
    val distanceMeters get() = Ble.distanceMeters(rssi, txPower?.let { it - 41 } ?: -59)

    /** Device type from the appearance, else a beacon format; null when the advertisement says nothing. */
    val typeName: String? get() = appearance?.let { BleNames.appearance(it) } ?: kind?.let { if (it == BeaconKind.IBEACON) "iBeacon" else "Eddystone" }

    /** Apple Continuity decode for devices that advertise no name or appearance; see [AppleContinuity]. */
    val apple: AppleInfo? by lazy { AppleContinuity.fromRaw(raw) }

    fun copy(rssi: Int = this.rssi, previousRssi: Int? = this.previousRssi, intervalMs: Int? = this.intervalMs) =
        BleDevice(address, name, rssi, company, txPower, connectable, lastSeen, kind, previousRssi, companyId, serviceUuids, appearance, raw, intervalMs)
}
