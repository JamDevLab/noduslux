package de.jamdevlab.noduslux.core

/** What UPnP says about a host (from its description XML). */
data class UpnpInfo(
    val friendlyName: String?, val manufacturer: String?, val modelName: String?,
    val deviceType: String?, val presentationUrl: String?,
)

object UpnpDesc {
    /** Reads the root device of a UPnP description; no XML parser needed for these flat fields. */
    fun parse(xml: String): UpnpInfo {
        fun tag(t: String) = tag(xml, t)
        return UpnpInfo(tag("friendlyName"), tag("manufacturer"), tag("modelName"), tag("deviceType"), tag("presentationURL"))
    }

    /** The text of the first flat `<t>` element, or null. */
    fun tag(xml: String, t: String) = Regex("<$t>\\s*([^<]*?)\\s*</$t>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }
}

/** What the discovery found for one host in this session; names per source, services and UPnP data. */
data class HostInfo(
    val names: Map<NameSource, String> = emptyMap(),
    val mac: String? = null,
    val mdns: List<MdnsService> = emptyList(),
    val upnp: UpnpInfo? = null,
    val upnpTypes: List<String> = emptyList(),
    val vendor: String? = null,
) {
    /** Names from every source plus what mDNS service instances say about the host. */
    val allNames: Map<NameSource, String> get() = names + (mdns.firstNotNullOfOrNull(MdnsTypes::deviceName)?.let { mapOf(NameSource.MDNS_SERVICE to it) }.orEmpty()) +
        (upnp?.friendlyName?.let { mapOf(NameSource.SSDP to it) }.orEmpty())
}

/** One line of the "Services" section on the device page. */
data class ServiceEntry(val title: String, val detail: String?, val port: Int, val url: String?)

object DeviceServices {
    /** mDNS services first (they carry names), then open ports that no mDNS service already covers. */
    fun build(ip: String, ports: List<Int>, info: HostInfo?): List<ServiceEntry> = buildList {
        val seen = mutableSetOf<Int>()
        info?.mdns?.forEach { s ->
            val model = s.txt["model"] ?: s.txt["md"] ?: s.txt["am"] ?: s.txt["ty"]
            add(ServiceEntry(MdnsTypes.label(s.type), listOfNotNull(s.name, model).joinToString(" · "), s.port, webUrl(ip, s.port, s.type)))
            if (s.port > 0) seen += s.port
        }
        info?.upnp?.let { u ->
            val detail = listOfNotNull(u.friendlyName, u.manufacturer, u.modelName).distinct().joinToString(" · ")
            if (detail.isNotEmpty()) add(ServiceEntry("UPnP", detail, 0, u.presentationUrl?.takeIf { it.startsWith("http://$ip") || it.startsWith("https://$ip") }))
        }
        ports.filter { it !in seen }.forEach { p -> add(ServiceEntry(Ports.COMMON[p] ?: "TCP", null, p, webUrl(ip, p, null))) }
    }

    private val HTTPS = setOf(443, 8443)
    private val HTTP = setOf(80, 8008, 8080, 8123, 32400)

    /** A link only for web ports (or an mDNS "_http" type); everything else is shown, not opened. */
    fun webUrl(ip: String, port: Int, mdnsType: String?): String? {
        val web = mdnsType?.startsWith("_http") == true || port in HTTPS || port in HTTP
        if (!web || port <= 0) return null
        val scheme = if (port in HTTPS || mdnsType?.startsWith("_https") == true) "https" else "http"
        return if (port == 80 || port == 443) "$scheme://$ip" else "$scheme://$ip:$port"
    }
}
