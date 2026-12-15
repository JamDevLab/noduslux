package de.jamdevlab.noduslux.core

enum class BleSort { SIGNAL, NAME, LAST_SEEN }

/** Chips above the list: a device must pass every active one. */
data class BleFilter(val named: Boolean = false, val connectable: Boolean = false, val strong: Boolean = false) {
    fun accepts(d: BleDevice) = (!named || d.name != null) && (!connectable || d.connectable) && (!strong || d.rssi >= STRONG_DBM)

    companion object { const val STRONG_DBM = -70 }
}

object BleList {
    /**
     * Filtered and sorted list. SIGNAL keeps the hysteresis order from [Ble.stableOrder]; the other sorts break ties by
     * that order too. "Last seen" works in 5 s steps, otherwise every advertisement would reshuffle the rows.
     */
    fun arrange(order: List<String>, devices: Map<String, BleDevice>, filter: BleFilter, sort: BleSort): List<BleDevice> {
        val base = order.mapNotNull { devices[it] }.filter(filter::accepts)
        return when (sort) {
            BleSort.SIGNAL -> base
            BleSort.NAME -> base.sortedWith(compareBy({ it.name == null }, { it.name?.lowercase() }))
            BleSort.LAST_SEEN -> base.sortedByDescending { it.lastSeen / 5_000 }
        }
    }

    /** Filled bars (1..4) for the row icon; the dBm value is always shown next to it. */
    fun bars(rssi: Int) = when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -80 -> 2
        else -> 1
    }
}
