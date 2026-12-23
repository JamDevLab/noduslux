package de.jamdevlab.noduslux.core

enum class PortState { OPEN, CLOSED, FILTERED }

object Ports {
    /** Every TCP port: seconds against a LAN host that refuses closed ports, minutes against one that drops them. */
    const val ALL = "1-65535"

    /** Well-known ports with a short service name; also the default scan list. */
    val COMMON: Map<Int, String> = linkedMapOf(
        21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP", 53 to "DNS", 80 to "HTTP", 110 to "POP3",
        111 to "RPC", 135 to "MS-RPC", 139 to "NetBIOS", 143 to "IMAP", 161 to "SNMP", 443 to "HTTPS",
        445 to "SMB", 548 to "AFP", 554 to "RTSP", 587 to "SMTP", 631 to "IPP", 993 to "IMAPS", 995 to "POP3S",
        1883 to "MQTT", 1900 to "UPnP", 3306 to "MySQL", 3389 to "RDP", 5000 to "UPnP/NAS", 5353 to "mDNS",
        5432 to "PostgreSQL", 5900 to "VNC", 8008 to "HTTP", 8080 to "HTTP-Alt", 8123 to "Home Assistant",
        8443 to "HTTPS-Alt", 8883 to "MQTTS", 9100 to "Printer", 32400 to "Plex", 62078 to "iOS sync",
    )

    /**
     * Parses "22, 80, 8000-8010" into a sorted, de-duplicated list.
     * Returns null for invalid input.
     */
    fun parseSpec(spec: String): List<Int>? {
        val result = sortedSetOf<Int>()
        for (raw in spec.split(',', ' ', ';')) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            val bounds = part.split('-').map { it.trim().toIntOrNull() ?: return null }
            val (from, to) = when (bounds.size) {
                1 -> bounds[0] to bounds[0]
                2 -> bounds[0] to bounds[1]
                else -> return null
            }
            if (from !in 1..65535 || to !in 1..65535 || from > to) return null
            result.addAll(from..to)
        }
        return result.toList().ifEmpty { null }
    }

    /**
     * Address to open an open port in the browser: known web ports, and ports without a known service
     * (often a web UI on 3000, 5000, 8000 ...). Null for services like SSH or SMB that a browser cannot use.
     */
    fun browserUrl(host: String, port: Int): String? {
        val h = if (':' in host && !host.startsWith("[")) "[$host]" else host
        return DeviceServices.webUrl(h, port, null) ?: if (port in COMMON) null else "http://$h:$port"
    }
}
