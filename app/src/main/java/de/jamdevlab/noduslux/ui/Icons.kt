package de.jamdevlab.noduslux.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.core.ToolId

/** Outline icons (24 dp, 1.8 stroke) drawn from SVG path data; tinted by Icon(). */
object NodusIcons {
    internal fun outline(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Ping = outline("ping", "M3 12h4l3-7 4 14 3-7h4")
    val Scan = outline("scan", "M4 5h16v10H4zM8 19h8M12 15v4")
    val Ports = outline("ports", "M4 6h16v12H4zM8 10v4M12 10v4M16 10v4")
    val Dns = outline("dns", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18")
    val Wol = outline("wol", "M12 3v8M7 6a8 8 0 1 0 10 0")
    val IpCalc = outline("ipcalc", "M5 3h14v18H5zM8 7h8M8 12h2M14 12h2M8 16h2M14 16h2")
    val Wifi = outline("wifi", "M2 9a15 15 0 0 1 20 0M5 13a10 10 0 0 1 14 0M8.5 16.5a5 5 0 0 1 7 0M12 20h.01")
    val Cell = outline("cell", "M5 20v-4M9 20v-8M13 20v-12M17 20v-16")
    val Lan = outline("lan", "M9 3h6v5H9zM4 16h6v5H4zM14 16h6v5h-6zM12 8v4M7 16v-4h10v4")
    val Lock = outline("lock", "M5 11h14v9H5zM8 11V8a4 4 0 0 1 8 0v3")
    val Bluetooth = outline("bluetooth", "M7 7l10 10-5 4V3l5 4L7 17")
    val Refresh = outline("refresh", "M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7")
    val Edit = outline("edit", "M4 20h4L19 9l-4-4L4 16z")
    val Home = outline("home", "M3 11l9-7 9 7v9H3z")
    val Devices = outline("devices", "M3 4h18v12H3zM8 20h8")
    val Share = outline("share", "M6 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6M18 3a3 3 0 1 0 0 6a3 3 0 1 0 0-6M18 15a3 3 0 1 0 0 6a3 3 0 1 0 0-6M8.6 10.6l6.8-4M8.6 13.4l6.8 4")
    val Back = outline("back", "M15 5l-7 7 7 7")
    val Settings = outline(
        "settings",
        "M19.15 10.55L21.42 10.77L21.42 13.23L19.15 13.45L18.08 16.03L19.53 17.79L17.79 19.53L16.03 18.08L13.45 19.15L13.23 21.42L10.77 21.42L10.55 19.15L7.97 18.08L6.21 19.53L4.47 17.79L5.92 16.03L4.85 13.45L2.58 13.23L2.58 10.77L4.85 10.55L5.92 7.97L4.47 6.21L6.21 4.47L7.97 5.92L10.55 4.85L10.77 2.58L13.23 2.58L13.45 4.85L16.03 5.92L17.79 4.47L19.53 6.21L18.08 7.97Z",
        "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
    )
    val Route = outline("route", "M6 19a2 2 0 1 0 0-4a2 2 0 1 0 0 4M18 9a2 2 0 1 0 0-4a2 2 0 1 0 0 4M6 15V9a4 4 0 0 1 4-4h6M18 9v6a4 4 0 0 1-4 4H8")
    val Copy = outline("copy", "M8 8h11v11H8zM5 16V5h11")
    val External = outline("external", "M14 4h6v6M10 14 20 4M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5")
    val Grid = outline("grid", "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z")
    val Up = outline("up", "M6 15l6-6 6 6")
    val Right = outline("right", "M9 6l6 6-6 6")
    val Close = outline("close", "M6 6l12 12M18 6L6 18")
    val Down = outline("down", "M6 9l6 6 6-6")
    val Check = outline("check", "M5 12l5 5 9-10")
    val Warning = outline("warning", "M12 4l9 16H3zM12 10v4M12 17h.01")
    val Error = outline("error", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 8v5M12 16h.01")
    val Offline = outline("offline", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M8 12h8")

    val Chip = outline("chip", "M6 6h12v12H6zM9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4")
    val Terminal = outline("terminal", "M4 6l6 6-6 6M12 18h8")
    val Mtu = outline("mtu", "M3 12h18M7 8l-4 4 4 4M17 8l4 4-4 4")
    val Shield = outline("shield", "M12 3l8 3v6c0 4.5-3.4 7.7-8 9-4.6-1.3-8-4.5-8-9V6zM9 12l2 2 4-4")
    val Http = outline("http", "M5 8h14l-4-4M19 16H5l4 4")
    val Broadcast = outline("broadcast", "M12 11a1 1 0 1 0 .01 0M8 8a5.7 5.7 0 0 0 0 8M16 8a5.7 5.7 0 0 1 0 8M5 5a10 10 0 0 0 0 14M19 5a10 10 0 0 1 0 14")
    val Chat = outline("chat", "M4 5h16v11H10l-5 4v-4H4z")
    val Bars = outline("bars", "M4 19h16M7 19v-6M12 19V5M17 19v-9")
    val Cube = outline("cube", "M12 3l9 5v8l-9 5-9-5V8zM12 12l9-4M12 12v9M12 12L3 8")

    val Document = outline("document", "M6 3h9l4 4v14H6zM14 3v5h5M9 12h7M9 16h7")
    val Pin = outline("pin", "M12 21s-7-6-7-11a7 7 0 0 1 14 0c0 5-7 11-7 11zM12 7.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5")
    val Gauge = outline("gauge", "M4 18a9 9 0 1 1 16 0M12 18l4-6")
    val Bolt = outline("bolt", "M13 3L5 14h6l-1 7 8-11h-6z")
    val Transfer = outline("transfer", "M8 20V4M4 8l4-4 4 4M16 4v16M12 16l4 4 4-4")

    val Ipv6 = outline("ipv6", "M5 4h14v16H5zM14 9h-3a2 2 0 0 0-2 2v2.5a1.5 1.5 0 0 0 3 0V12a1.5 1.5 0 0 0-1.5-1.5H9")
    val Portal = outline("portal", "M5 3h10v18H5zM15 6l4 2v8l-4 2M11 12h.01")
    val Drop = outline("drop", "M12 3c4 5 6 8 6 11a6 6 0 0 1-12 0c0-3 2-6 6-11z")
    val Search = outline("search", "M4 11a7 7 0 1 0 14 0a7 7 0 1 0-14 0M16 16l5 5")
    val Sort = outline("sort", "M4 7h16M7 12h10M10 17h4")
    val Clock = outline("clock", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 7v5l3 2")

    fun of(tool: ToolId): ImageVector = when (tool) {
        ToolId.PING -> Ping
        ToolId.SCAN -> Scan
        ToolId.PORTS -> Ports
        ToolId.DNS -> Dns
        ToolId.WOL -> Wol
        ToolId.IPCALC -> IpCalc
        ToolId.WIFI -> Wifi
        ToolId.BLE, ToolId.GATT, ToolId.BEACON, ToolId.TRACKER -> Bluetooth
        ToolId.CELL -> Cell
        ToolId.VPN -> Lock
        ToolId.TRACE -> Route
        ToolId.MTU -> Mtu
        ToolId.TLS -> Shield
        ToolId.HTTP -> Http
        ToolId.MDNS -> Broadcast
        ToolId.SSDP -> Cube
        ToolId.TCP -> Terminal
        ToolId.MODULE -> Chip
        ToolId.WHOIS -> Document
        ToolId.PUBLIC_IP -> Pin
        ToolId.DNSBENCH -> Gauge
        ToolId.SPEEDTEST -> Bolt
        ToolId.IPERF -> Transfer
        ToolId.MQTT -> Chat
        ToolId.SNMP -> Bars
        ToolId.FRITZ -> Lan
        ToolId.IGD -> Cube
        ToolId.IPV6 -> Ipv6
        ToolId.CAPTIVE -> Portal
        ToolId.DNSLEAK -> Drop
        ToolId.NTP -> Clock
        ToolId.ROAMING -> Wifi
    }
}
