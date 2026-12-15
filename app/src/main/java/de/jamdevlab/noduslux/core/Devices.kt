package de.jamdevlab.noduslux.core

/** A device seen in a network. Android 10+ hides MAC addresses, so the IP is the identity. */
data class KnownDevice(
    val ip: String,
    val name: String?,
    val firstSeen: Long,
    val lastSeen: Long,
    val openPorts: List<Int> = emptyList(),
    /** Name the user typed; wins over every resolved [name]. */
    val userName: String? = null,
    /** MAC from a NetBIOS answer (Android hides it otherwise). */
    val mac: String? = null,
    /** [DeviceType.key] guessed in the last scan, and the one the user picked (wins). */
    val kind: String? = null,
    val kindOverride: String? = null,
    /** Free text of the user, at most [NOTE_MAX] characters. */
    val note: String? = null,
) {
    val displayName: String? get() = userName ?: name
}

/** One host found by a scan. */
data class ScanHit(val ip: String, val name: String?, val openPorts: List<Int>, val latencyMs: Int? = null)

/** [latencyMs] is the fastest probe answer of the last scan; it is not stored. */
data class DeviceView(val device: KnownDevice, val online: Boolean, val isNew: Boolean, val latencyMs: Int? = null)

object DeviceProfile {
    const val NOTE_MAX = 500

    /**
     * Merges a finished scan into the stored devices of one network.
     * Hits update or add devices; devices not found keep their data and show as offline.
     * "New" means first seen in this scan while the profile already had devices before.
     */
    fun merge(known: List<KnownDevice>, hits: List<ScanHit>, now: Long): List<DeviceView> {
        val byIp = known.associateBy { it.ip }
        val hitIps = hits.map { it.ip }.toSet()
        val updated = hits.map { hit ->
            val old = byIp[hit.ip]
            val device = KnownDevice(
                ip = hit.ip,
                name = hit.name ?: old?.name,
                firstSeen = old?.firstSeen ?: now,
                lastSeen = now,
                openPorts = hit.openPorts.ifEmpty { old?.openPorts.orEmpty() },
                userName = old?.userName, mac = old?.mac, kind = old?.kind, kindOverride = old?.kindOverride, note = old?.note,
            )
            DeviceView(device, online = true, isNew = old == null && known.isNotEmpty(), latencyMs = hit.latencyMs)
        }
        val offline = known.filter { it.ip !in hitIps }.map { DeviceView(it, online = false, isNew = false) }
        return sortByIp(updated) + sortByIp(offline)
    }

    private fun sortByIp(list: List<DeviceView>) =
        list.sortedBy { Ipv4.parse(it.device.ip)?.toLong()?.and(0xFFFFFFFFL) ?: Long.MAX_VALUE }
}

/** Counts for the home card. "Online" and "new" refer to the last scan (the newest lastSeen). */
data class DeviceSummary(val online: Int, val new: Int, val offline: Int, val lastScan: Long)

fun summarize(devices: List<KnownDevice>): DeviceSummary? {
    val last = devices.maxOfOrNull { it.lastSeen } ?: return null
    val seen = devices.filter { it.lastSeen == last }
    // Devices first seen in the last scan are only "new" if the network was scanned before.
    val new = if (devices.any { it.firstSeen < last }) seen.count { it.firstSeen == last } else 0
    return DeviceSummary(seen.size, new, devices.size - seen.size, last)
}
