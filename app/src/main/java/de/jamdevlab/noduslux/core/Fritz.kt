package de.jamdevlab.noduslux.core

import java.util.Locale

/** Labels of the key/value rows in the router tools; the UI maps them to strings. */
enum class RouterField {
    STATUS, SYNC_DOWN, SYNC_UP, MAX_DOWN, MAX_UP, ATTEN_DOWN, ATTEN_UP, SNR_DOWN, SNR_UP, CRC, FEC, ERRORED_SECS, SEVERE_SECS,
    SENT, RECEIVED, ACCESS_TYPE, LINK_STATUS, EXTERNAL_IP, UPTIME,
    SSID, CHANNEL, STANDARD, CLIENTS,
}

/** A titled group of rows. */
data class RouterBlock(val title: String?, val rows: List<Pair<RouterField, String>>)

data class FritzHost(val name: String, val ip: String, val mac: String, val active: Boolean, val iface: String)

enum class CallType { IN, OUT, MISSED, OTHER }

data class FritzCall(val type: CallType, val number: String, val name: String?, val date: String, val duration: String)

object Fritz {
    const val PORT = 49000
    const val MAX_CALLS = 30

    private fun Map<String, String>.num(k: String) = this[k]?.toLongOrNull()

    fun rate(kbit: Long?) = kbit?.let { String.format(Locale.ROOT, "%.1f Mbit/s", it / 1000.0) }
    fun tenthsDb(v: Long?) = v?.let { String.format(Locale.ROOT, "%.1f dB", it / 10.0) }

    fun bytes(n: Long?): String? {
        n ?: return null
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var v = n.toDouble(); var i = 0
        while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
        return if (i == 0) "$n B" else String.format(Locale.ROOT, "%.1f %s", v, units[i])
    }

    fun duration(sec: Long?): String? {
        sec ?: return null
        val d = sec / 86_400; val h = sec % 86_400 / 3600; val m = sec % 3600 / 60
        return if (d > 0) "$d d $h h $m min" else if (h > 0) "$h h $m min" else "$m min ${sec % 60} s"
    }

    private fun rows(vararg r: Pair<RouterField, String?>) = r.mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } }

    /** WANDSLInterfaceConfig GetInfo and GetStatisticsTotal; noise margin and attenuation come in tenths of dB. */
    fun dsl(info: Map<String, String>, stats: Map<String, String>?): RouterBlock {
        fun pair(a: String?, b: String?) = if (a == null) null else if (b == null) a else "$a / $b"
        val s = stats.orEmpty()
        return RouterBlock(null, rows(
            RouterField.STATUS to info["NewStatus"],
            RouterField.SYNC_DOWN to rate(info.num("NewDownstreamCurrRate")),
            RouterField.SYNC_UP to rate(info.num("NewUpstreamCurrRate")),
            RouterField.MAX_DOWN to rate(info.num("NewDownstreamMaxRate")),
            RouterField.MAX_UP to rate(info.num("NewUpstreamMaxRate")),
            RouterField.ATTEN_DOWN to tenthsDb(info.num("NewDownstreamAttenuation")),
            RouterField.ATTEN_UP to tenthsDb(info.num("NewUpstreamAttenuation")),
            RouterField.SNR_DOWN to tenthsDb(info.num("NewDownstreamNoiseMargin")),
            RouterField.SNR_UP to tenthsDb(info.num("NewUpstreamNoiseMargin")),
            // Local / remote end.
            RouterField.CRC to pair(s["NewCRCErrors"], s["NewATUCCRCErrors"]),
            RouterField.FEC to pair(s["NewFECErrors"], s["NewATUCFECErrors"]),
            RouterField.ERRORED_SECS to s["NewErroredSecs"],
            RouterField.SEVERE_SECS to s["NewSeverelyErroredSecs"],
        ))
    }

    fun wan(props: Map<String, String>, sent: Map<String, String>, received: Map<String, String>, ip: Map<String, String>, status: Map<String, String>) =
        RouterBlock(null, rows(
            RouterField.EXTERNAL_IP to ip["NewExternalIPAddress"],
            RouterField.STATUS to status["NewConnectionStatus"],
            RouterField.UPTIME to duration(status.num("NewUptime")),
            RouterField.ACCESS_TYPE to props["NewWANAccessType"],
            RouterField.LINK_STATUS to props["NewPhysicalLinkStatus"],
            RouterField.SYNC_DOWN to rate(props.num("NewLayer1DownstreamMaxBitRate")?.div(1000)),
            RouterField.SYNC_UP to rate(props.num("NewLayer1UpstreamMaxBitRate")?.div(1000)),
            RouterField.SENT to bytes(sent.num("NewTotalBytesSent")),
            RouterField.RECEIVED to bytes(received.num("NewTotalBytesReceived")),
        ))

    fun wlan(n: Int, info: Map<String, String>, assoc: Map<String, String>?) = RouterBlock("WLAN $n", rows(
        RouterField.SSID to info["NewSSID"],
        RouterField.STATUS to info["NewStatus"],
        RouterField.CHANNEL to info["NewChannel"],
        RouterField.STANDARD to info["NewStandard"],
        RouterField.CLIENTS to assoc?.get("NewTotalAssociations"),
    ))

    /** The XML behind X_AVM-DE_GetHostListPath. */
    fun hostList(xml: String): List<FritzHost> = Soap.blocks(xml, "Item").mapNotNull { b ->
        val ip = Soap.tag(b, "IPAddress") ?: return@mapNotNull null
        FritzHost(Soap.tag(b, "HostName").orEmpty(), ip, Soap.tag(b, "MACAddress").orEmpty(), Soap.tag(b, "Active") == "1", Soap.tag(b, "InterfaceType").orEmpty())
    }

    /** One GetGenericHostEntry answer. */
    fun host(v: Map<String, String>): FritzHost? = v["NewIPAddress"]?.takeIf { it.isNotBlank() }?.let {
        FritzHost(v["NewHostName"].orEmpty(), it, v["NewMACAddress"].orEmpty(), v["NewActive"] == "1", v["NewInterfaceType"].orEmpty())
    }

    /** The XML behind GetCallList, newest first as the box sends it. */
    fun calls(xml: String, max: Int = MAX_CALLS): List<FritzCall> = Soap.blocks(xml, "Call").take(max).map { b ->
        val type = when (Soap.tag(b, "Type")) { "1", "9" -> CallType.IN; "2", "10" -> CallType.MISSED; "3", "11" -> CallType.OUT; else -> CallType.OTHER }
        val number = (if (type == CallType.OUT) Soap.tag(b, "Called") else Soap.tag(b, "Caller")) ?: Soap.tag(b, "CallerNumber") ?: Soap.tag(b, "CalledNumber").orEmpty()
        FritzCall(type, number, Soap.tag(b, "Name"), Soap.tag(b, "Date").orEmpty(), Soap.tag(b, "Duration").orEmpty())
    }

    private fun normMac(m: String) = m.uppercase().replace("-", ":")

    /**
     * Gives stored devices of the network the name the router knows, matched by IP or MAC. Names the user typed
     * stay, devices not stored yet are not added. Returns the new list and how many devices changed.
     */
    fun applyNames(devices: List<KnownDevice>, hosts: List<FritzHost>): Pair<List<KnownDevice>, Int> {
        var changed = 0
        val out = devices.map { d ->
            val h = hosts.firstOrNull { it.ip == d.ip || (d.mac != null && it.mac.isNotEmpty() && normMac(it.mac) == normMac(d.mac)) }
            if (h == null || h.name.isBlank() || d.userName != null) d
            else d.copy(userName = h.name, mac = d.mac ?: h.mac.takeIf { it.isNotEmpty() }).also { changed++ }
        }
        return out to changed
    }
}

/** One entry of the IGD port mapping table. */
data class PortMapping(val protocol: String, val externalPort: String, val internalClient: String, val internalPort: String, val enabled: Boolean, val description: String, val remoteHost: String, val lease: Long)

/** Everything the UPnP-IGD tool found; filled in step by step. */
data class IgdInfo(
    val location: String, val friendlyName: String? = null, val manufacturer: String? = null, val model: String? = null,
    val serviceType: String? = null, val externalIp: String? = null, val status: String? = null, val uptime: Long? = null,
    val lastError: String? = null, val mappings: List<PortMapping> = emptyList(), val mappingsDone: Boolean = false,
)

object Igd {
    const val MAX_MAPPINGS = 128
    val TARGETS = listOf("urn:schemas-upnp-org:device:InternetGatewayDevice:1", "urn:schemas-upnp-org:device:InternetGatewayDevice:2")
    val CONNECTION = listOf("WANIPConnection:2", "WANIPConnection:1", "WANPPPConnection:1")

    /**
     * LOCATION of an IGD reply, preferring the sender [gateway]. The location must point at the sender itself,
     * so a reply cannot make the app fetch from another host.
     */
    fun location(replies: List<Pair<String, String>>, gateway: String?): String? {
        val hits = replies.mapNotNull { (ip, text) ->
            val h = Ssdp.parse(text)
            val loc = h["LOCATION"] ?: return@mapNotNull null
            if (TARGETS.none { it.equals(h["ST"], ignoreCase = true) } || runCatching { java.net.URI(loc).host }.getOrNull() != ip) null else ip to loc
        }
        return (hits.firstOrNull { it.first == gateway } ?: hits.firstOrNull())?.second
    }

    fun mapping(v: Map<String, String>) = PortMapping(
        v["NewProtocol"].orEmpty(), v["NewExternalPort"].orEmpty(), v["NewInternalClient"].orEmpty(), v["NewInternalPort"].orEmpty(),
        v["NewEnabled"] == "1", v["NewPortMappingDescription"].orEmpty(), v["NewRemoteHost"].orEmpty(), v["NewLeaseDuration"]?.toLongOrNull() ?: 0,
    )
}
