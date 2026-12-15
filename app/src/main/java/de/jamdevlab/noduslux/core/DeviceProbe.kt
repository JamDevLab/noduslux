package de.jamdevlab.noduslux.core

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What a line of the extra device query means; the UI maps each to a localized label. */
enum class ProbeField {
    SERVER, TITLE, CERT_SUBJECT, CERT_ISSUER, CERT_SELF_SIGNED, CERT_EXPIRES, BANNER,
    SYS_DESCR, SYS_NAME, SYS_UPTIME, SYS_CONTACT, SYS_LOCATION,
    NAME, MODEL, STATE, SUPPLY, FIRMWARE, MAC, ID, API, BOARD, PLATFORM, ROOM,
}

/** One fact about a device and where it came from ([source] is a protocol name like "HTTP :80"). */
data class ProbeLine(val source: String, val field: ProbeField, val value: String)

/** The extra queries the user can start on a device page; each runs only if the plan says so. */
enum class Probe { WEB, SSH, FTP, SMTP, TELNET, SNMP, IPP, CAST, SHELLY, TASMOTA, HUE, SONOS, ESPHOME }

/** Which probes make sense and parsers for what they return. No network code. */
object DeviceProbes {
    private val WEB_PORTS = listOf(80, 443, 8080, 8443)
    private val HTTPS_PORTS = setOf(443, 8443)

    /** Web ports to query with their scheme: open standard web ports plus mDNS "_http(s)" ports. */
    fun webPorts(ports: List<Int>, info: HostInfo?): List<Pair<Int, Boolean>> {
        val fromMdns = info?.mdns.orEmpty().filter { it.type.startsWith("_http") && it.port > 0 }.map { it.port to it.type.startsWith("_https") }
        val fromPorts = WEB_PORTS.filter { it in ports }.map { it to (it in HTTPS_PORTS) }
        return (fromPorts + fromMdns).distinctBy { it.first }.take(4)
    }

    /** Port open, or a hint (name, vendor, mDNS or UPnP data) says the device offers the service. */
    fun plan(ports: List<Int>, info: HostInfo?, name: String?, type: DeviceType): Set<Probe> = buildSet {
        val mdns = info?.mdns.orEmpty().map { it.type }
        val text = listOfNotNull(name, info?.vendor, info?.upnp?.friendlyName, info?.upnp?.manufacturer, info?.upnp?.modelName).joinToString(" ").lowercase()
        fun has(vararg w: String) = w.any { it in text }
        fun mdns(prefix: String) = mdns.any { it.startsWith(prefix) }
        if (webPorts(ports, info).isNotEmpty()) add(Probe.WEB)
        if (22 in ports) add(Probe.SSH)
        if (21 in ports) add(Probe.FTP)
        if (25 in ports || 587 in ports) add(Probe.SMTP)
        if (23 in ports) add(Probe.TELNET)
        // SNMP is UDP, a TCP port scan cannot see it: ask the device classes that usually have it.
        if (161 in ports || type in setOf(DeviceType.ROUTER, DeviceType.PRINTER, DeviceType.NAS) || mdns("_ipp")) add(Probe.SNMP)
        if (631 in ports || mdns("_ipp")) add(Probe.IPP)
        if (8008 in ports || mdns("_googlecast") || has("chromecast", "google")) add(Probe.CAST)
        if (80 in ports && (has("shelly") || mdns("_shelly"))) add(Probe.SHELLY)
        if (80 in ports && (has("tasmota", "espressif") || type == DeviceType.IOT)) add(Probe.TASMOTA)
        if (mdns("_hue") || has("philips hue", "signify") || (80 in ports && has("hue"))) add(Probe.HUE)
        if (1400 in ports || has("sonos")) add(Probe.SONOS)
        if (mdns("_esphomelib")) add(Probe.ESPHOME)
    }

    // ---- HTTP, TLS, banners

    /** The page title, whitespace collapsed; null if there is none. */
    fun htmlTitle(body: String): String? =
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(body)
            ?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }?.take(120)

    /** Subject and expiry always; the issuer only if it differs, otherwise the certificate is self-signed. */
    fun tlsLines(source: String, subject: String, issuer: String, notAfterMs: Long): List<ProbeLine> {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(notAfterMs))
        return listOf(
            ProbeLine(source, ProbeField.CERT_SUBJECT, subject),
            if (subject == issuer) ProbeLine(source, ProbeField.CERT_SELF_SIGNED, "") else ProbeLine(source, ProbeField.CERT_ISSUER, issuer),
            ProbeLine(source, ProbeField.CERT_EXPIRES, date),
        )
    }

    /** First printable line of a greeting; Telnet option bytes and control characters are dropped. */
    fun bannerLine(bytes: ByteArray): String? =
        String(bytes, Charsets.ISO_8859_1).lineSequence().map { l -> l.filter { it in ' '..'~' }.trim() }.firstOrNull { it.isNotEmpty() }?.take(120)

    // ---- SNMP

    val SNMP_OIDS = listOf("1.3.6.1.2.1.1.1.0", "1.3.6.1.2.1.1.3.0", "1.3.6.1.2.1.1.4.0", "1.3.6.1.2.1.1.5.0", "1.3.6.1.2.1.1.6.0")
    private val SNMP_FIELDS = listOf(ProbeField.SYS_DESCR, ProbeField.SYS_UPTIME, ProbeField.SYS_CONTACT, ProbeField.SYS_NAME, ProbeField.SYS_LOCATION)

    fun snmpLines(m: SnmpMessage): List<ProbeLine> = m.varbinds.mapNotNull { vb ->
        val field = SNMP_FIELDS.getOrNull(SNMP_OIDS.indexOf(vb.oid)) ?: return@mapNotNull null
        if (vb.value is SnmpValue.NoSuchObject || vb.value is SnmpValue.NoSuchInstance || vb.value is SnmpValue.EndOfMibView || vb.value is SnmpValue.Null) return@mapNotNull null
        Snmp.format(vb.oid, vb.value).trim().takeIf { it.isNotEmpty() }?.let { ProbeLine("SNMP", field, it.take(200)) }
    }

    // ---- IPP

    /** An IPP 1.1 Get-Printer-Attributes request for the few attributes we show. */
    fun ippRequest(printerUri: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v shr 8); out.write(v and 0xFF) }
        fun attr(tag: Int, name: String, value: String) {
            out.write(tag); u16(name.length); out.write(name.toByteArray()); u16(value.toByteArray().size); out.write(value.toByteArray())
        }
        u16(0x0101); u16(0x000B); out.write(byteArrayOf(0, 0, 0, 1))
        out.write(0x01)
        attr(0x47, "attributes-charset", "utf-8")
        attr(0x48, "attributes-natural-language", "en")
        attr(0x45, "printer-uri", printerUri)
        val wanted = listOf("printer-make-and-model", "printer-state", "marker-names", "marker-levels")
        wanted.forEachIndexed { i, w ->
            out.write(0x44); if (i == 0) { u16("requested-attributes".length); out.write("requested-attributes".toByteArray()) } else u16(0)
            u16(w.length); out.write(w.toByteArray())
        }
        out.write(0x03)
        return out.toByteArray()
    }

    /** Attribute name to values of an IPP response; integers and enums as decimal text. Stops at malformed data. */
    fun ippParse(b: ByteArray): Map<String, List<String>> {
        val map = LinkedHashMap<String, MutableList<String>>()
        var p = 8
        var last: String? = null
        fun u16(): Int { val v = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF); p += 2; return v }
        try {
            while (p < b.size) {
                val tag = b[p++].toInt() and 0xFF
                if (tag == 0x03) break
                if (tag <= 0x05) continue
                val nameLen = u16(); val name = String(b, p, nameLen, Charsets.UTF_8); p += nameLen
                val valLen = u16()
                val value = if ((tag == 0x21 || tag == 0x23) && valLen == 4) {
                    ((b[p].toInt() and 0xFF shl 24) or (b[p + 1].toInt() and 0xFF shl 16) or (b[p + 2].toInt() and 0xFF shl 8) or (b[p + 3].toInt() and 0xFF)).toString()
                } else String(b, p, valLen, Charsets.UTF_8)
                p += valLen
                if (nameLen > 0) last = name
                last?.let { map.getOrPut(it) { mutableListOf() }.add(value) }
            }
        } catch (_: IndexOutOfBoundsException) { }
        return map
    }

    fun ippLines(response: ByteArray): List<ProbeLine> {
        val a = ippParse(response)
        val state = a["printer-state"]?.firstOrNull()?.let { mapOf("3" to "idle", "4" to "processing", "5" to "stopped")[it] }
        val names = a["marker-names"].orEmpty()
        val levels = a["marker-levels"].orEmpty()
        return listOfNotNull(
            a["printer-make-and-model"]?.firstOrNull()?.let { ProbeLine("IPP", ProbeField.MODEL, it) },
            state?.let { ProbeLine("IPP", ProbeField.STATE, it) },
        ) + names.mapIndexedNotNull { i, n -> levels.getOrNull(i)?.toIntOrNull()?.takeIf { it in 0..100 }?.let { ProbeLine("IPP", ProbeField.SUPPLY, "$n: $it %") } }
    }

    // ---- JSON and XML replies of smart devices

    private fun json(s: String) = runCatching { JSONObject(s) }.getOrNull()
    private fun JSONObject.str(k: String) = optString(k).takeIf { has(k) && it.isNotEmpty() && it != "null" }

    fun eurekaLines(body: String): List<ProbeLine> = json(body)?.let { j ->
        listOfNotNull(
            j.str("name")?.let { ProbeLine("Cast :8008", ProbeField.NAME, it) },
            j.str("build_version")?.let { ProbeLine("Cast :8008", ProbeField.FIRMWARE, it) },
            j.str("mac_address")?.let { ProbeLine("Cast :8008", ProbeField.MAC, it) },
        )
    }.orEmpty()

    fun shellyLines(body: String): List<ProbeLine> = json(body)?.let { j ->
        listOfNotNull(
            j.str("name")?.let { ProbeLine("Shelly", ProbeField.NAME, it) },
            (j.str("model") ?: j.str("type"))?.let { ProbeLine("Shelly", ProbeField.MODEL, it) },
            (j.str("ver") ?: j.str("fw"))?.let { ProbeLine("Shelly", ProbeField.FIRMWARE, it) },
            j.str("mac")?.let { ProbeLine("Shelly", ProbeField.MAC, it) },
        )
    }.orEmpty()

    fun tasmotaLines(body: String): List<ProbeLine> = json(body)?.let { j ->
        val fwr = j.optJSONObject("StatusFWR"); val net = j.optJSONObject("StatusNET"); val st = j.optJSONObject("Status")
        listOfNotNull(
            st?.str("DeviceName")?.let { ProbeLine("Tasmota", ProbeField.NAME, it) },
            fwr?.str("Version")?.let { ProbeLine("Tasmota", ProbeField.FIRMWARE, it) },
            fwr?.str("Hardware")?.let { ProbeLine("Tasmota", ProbeField.BOARD, it) },
            net?.str("Mac")?.let { ProbeLine("Tasmota", ProbeField.MAC, it) },
        )
    }.orEmpty()

    fun hueLines(body: String): List<ProbeLine> = json(body)?.let { j ->
        listOfNotNull(
            j.str("name")?.let { ProbeLine("Hue", ProbeField.NAME, it) },
            j.str("modelid")?.let { ProbeLine("Hue", ProbeField.MODEL, it) },
            j.str("swversion")?.let { ProbeLine("Hue", ProbeField.FIRMWARE, it) },
            j.str("apiversion")?.let { ProbeLine("Hue", ProbeField.API, it) },
            j.str("bridgeid")?.let { ProbeLine("Hue", ProbeField.ID, it) },
            j.str("mac")?.let { ProbeLine("Hue", ProbeField.MAC, it) },
        )
    }.orEmpty()

    fun sonosLines(xml: String): List<ProbeLine> {
        fun t(n: String) = UpnpDesc.tag(xml, n)
        return listOfNotNull(
            t("roomName")?.let { ProbeLine("Sonos", ProbeField.ROOM, it) },
            t("modelName")?.let { ProbeLine("Sonos", ProbeField.MODEL, it) },
            t("softwareVersion")?.let { ProbeLine("Sonos", ProbeField.FIRMWARE, it) },
            t("serialNum")?.let { ProbeLine("Sonos", ProbeField.ID, it) },
        )
    }

    /** ESPHome announces itself over mDNS: board, platform, version and MAC are in the TXT record. */
    fun esphomeLines(info: HostInfo?): List<ProbeLine> = info?.mdns.orEmpty().firstOrNull { it.type.startsWith("_esphomelib") }?.let { s ->
        listOfNotNull(
            (s.txt["friendly_name"] ?: s.name).takeIf { it.isNotEmpty() }?.let { ProbeLine("ESPHome", ProbeField.NAME, it) },
            s.txt["version"]?.let { ProbeLine("ESPHome", ProbeField.FIRMWARE, it) },
            s.txt["board"]?.let { ProbeLine("ESPHome", ProbeField.BOARD, it) },
            s.txt["platform"]?.let { ProbeLine("ESPHome", ProbeField.PLATFORM, it) },
            s.txt["mac"]?.let { ProbeLine("ESPHome", ProbeField.MAC, it) },
        )
    }.orEmpty()
}
