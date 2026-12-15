package de.jamdevlab.noduslux.core

/**
 * Every tool of the app. The [key] is stored in settings: never rename it.
 * [onHome]: shown as a home tile by default; rarer tools start hidden and are one tap away in "Edit".
 * [listed]: false for screens that need a target and are only opened from another tool (no tile, no search hit).
 */
enum class ToolId(val key: String, val onHome: Boolean = true, val listed: Boolean = true) {
    PING("ping"), SCAN("scan"), WIFI("wifi"), BLE("ble"), PORTS("ports"), DNS("dns"), CELL("cell", onHome = false), VPN("vpn"),
    WOL("wol"), IPCALC("ipcalc", onHome = false), TRACE("trace"),
    MTU("mtu", onHome = false), TLS("tls", onHome = false), HTTP("http", onHome = false),
    MDNS("mdns", onHome = false), SSDP("ssdp", onHome = false), TCP("tcp", onHome = false), MODULE("esp32", onHome = false),
    WHOIS("whois", onHome = false), PUBLIC_IP("publicip"), DNSBENCH("dnsbench", onHome = false),
    SPEEDTEST("speedtest"), IPERF("iperf", onHome = false),
    MQTT("mqtt", onHome = false), SNMP("snmp", onHome = false),
    FRITZ("fritz", onHome = false), IGD("igd", onHome = false),
    IPV6("ipv6", onHome = false), CAPTIVE("captive", onHome = false), DNSLEAK("dnsleak", onHome = false), NTP("ntp", onHome = false), ROAMING("roaming", onHome = false),
    GATT("gatt", onHome = false, listed = false), BEACON("beacon", onHome = false, listed = false), TRACKER("tracker");

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

data class Tile(val tool: ToolId, val visible: Boolean)

/** Order and visibility of the home tiles, stored as "ping,scan,-wol" ("-" = hidden). */
object TileConfig {
    /** The twelve tiles shown on a fresh install, in this order; every other listed tool follows hidden. */
    private val FIRST = listOf(
        ToolId.PING, ToolId.SCAN, ToolId.WIFI, ToolId.BLE, ToolId.SPEEDTEST, ToolId.DNS,
        ToolId.TRACE, ToolId.PORTS, ToolId.PUBLIC_IP, ToolId.TRACKER, ToolId.WOL, ToolId.VPN,
    )
    val DEFAULT: List<Tile> = FIRST.map { Tile(it, true) } +
        ToolId.entries.filter { it.listed && it !in FIRST }.map { Tile(it, false) }

    fun encode(tiles: List<Tile>): String = tiles.joinToString(",") { (if (it.visible) "" else "-") + it.tool.key }

    /**
     * Keeps the stored order, drops unknown keys and duplicates, and appends tools that are
     * new since the config was saved (hidden), so a new tool is never lost.
     */
    fun decode(stored: String?): List<Tile> {
        if (stored.isNullOrBlank()) return DEFAULT
        val seen = mutableSetOf<ToolId>()
        val tiles = stored.split(',').mapNotNull { raw ->
            val hidden = raw.startsWith("-")
            val tool = ToolId.fromKey(raw.removePrefix("-").trim()) ?: return@mapNotNull null
            if (!seen.add(tool)) null else Tile(tool, !hidden)
        }
        return tiles + ToolId.entries.filter { it.listed && it !in seen }.map { Tile(it, it.onHome) }
    }

    fun move(tiles: List<Tile>, from: Int, to: Int): List<Tile> {
        if (from !in tiles.indices || to !in tiles.indices || from == to) return tiles
        return tiles.toMutableList().apply { add(to, removeAt(from)) }
    }
}
