package de.jamdevlab.noduslux.core

enum class PortState { OPEN, CLOSED, FILTERED }

object Ports {
    /** Upper bound for one scan, so a typo like "1-65535" on a slow link does not run for minutes. */
    const val MAX_PORTS = 4096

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
     * Returns null for invalid input or more than [MAX_PORTS] ports.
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
            if (result.size + (to - from + 1) > MAX_PORTS) return null
            result.addAll(from..to)
        }
        return result.toList().ifEmpty { null }
    }
}
