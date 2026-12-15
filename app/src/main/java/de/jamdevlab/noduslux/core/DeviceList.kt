package de.jamdevlab.noduslux.core

enum class DeviceSort { IP, NAME, TYPE, SEEN }

object DeviceList {
    private fun ipKey(d: DeviceView) = Ipv4.parse(d.device.ip)?.toLong()?.and(0xFFFFFFFFL) ?: Long.MAX_VALUE

    /** The type shown for a device: the user's choice, else gateway/own phone, else the last guess. */
    fun typeOf(d: KnownDevice, gateway: String?, self: String?): DeviceType =
        DeviceType.fromKey(d.kindOverride)
            ?: if (d.ip == gateway) DeviceType.ROUTER else if (d.ip == self) DeviceType.PHONE else DeviceType.fromKey(d.kind) ?: DeviceType.UNKNOWN

    fun sort(list: List<DeviceView>, by: DeviceSort, typeOf: (DeviceView) -> DeviceType): List<DeviceView> = when (by) {
        DeviceSort.IP -> list.sortedBy(::ipKey)
        // Unnamed devices go last.
        DeviceSort.NAME -> list.sortedWith(compareBy<DeviceView>({ it.device.displayName == null }, { it.device.displayName?.lowercase() }, ::ipKey))
        DeviceSort.TYPE -> list.sortedWith(compareBy<DeviceView>({ typeOf(it).ordinal }, ::ipKey))
        DeviceSort.SEEN -> list.sortedWith(compareBy<DeviceView>({ -it.device.lastSeen }, ::ipKey))
    }

    /** Every word of [query] must appear in the name, IP, MAC or [typeLabel]. */
    fun matches(d: DeviceView, query: String, typeLabel: String): Boolean {
        val hay = listOfNotNull(d.device.displayName, d.device.ip, d.device.mac, typeLabel).joinToString(" ").lowercase()
        return query.lowercase().split(' ').filter { it.isNotEmpty() }.all { it in hay }
    }
}
