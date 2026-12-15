package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.DeviceProbes
import de.jamdevlab.noduslux.core.HostInfo
import de.jamdevlab.noduslux.core.Probe
import de.jamdevlab.noduslux.core.ProbeField
import de.jamdevlab.noduslux.core.ProbeLine
import de.jamdevlab.noduslux.core.Snmp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * The "query more" button of the device page: a few short requests to ONE host, only the ones the
 * plan allows, only on the user's tap. Each result is reported through [onLines] as soon as it arrives.
 */
object DeviceQuery {
    private const val TIMEOUT_MS = 1_500

    suspend fun run(ip: String, ports: List<Int>, info: HostInfo?, plan: Set<Probe>, onLines: (List<ProbeLine>) -> Unit) = coroutineScope {
        fun go(block: suspend () -> List<ProbeLine>) = launch { runCatching { block() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(onLines) }
        if (Probe.ESPHOME in plan) onLines(DeviceProbes.esphomeLines(info))
        if (Probe.WEB in plan) DeviceProbes.webPorts(ports, info).forEach { (port, tls) -> go { web(ip, port, tls) } }
        if (Probe.SSH in plan) go { banner(ip, 22, "SSH") }
        if (Probe.FTP in plan) go { banner(ip, 21, "FTP") }
        if (Probe.SMTP in plan) go { banner(ip, if (25 in ports) 25 else 587, "SMTP") }
        if (Probe.TELNET in plan) go { banner(ip, 23, "Telnet") }
        if (Probe.SNMP in plan) go { snmp(ip) }
        if (Probe.IPP in plan) go { ipp(ip) }
        if (Probe.CAST in plan) go { DeviceProbes.eurekaLines(get(ip, 8008, false, "/setup/eureka_info").body) }
        if (Probe.SHELLY in plan) go { DeviceProbes.shellyLines(get(ip, 80, false, "/shelly").body) }
        if (Probe.TASMOTA in plan) go { DeviceProbes.tasmotaLines(get(ip, 80, false, "/cm?cmnd=Status%200").body) }
        if (Probe.HUE in plan) go { DeviceProbes.hueLines(get(ip, 80, false, "/api/config").body) }
        if (Probe.SONOS in plan) go { DeviceProbes.sonosLines(get(ip, 1400, false, "/xml/device_description.xml").body) }
    }

    private class Reply(val body: String, val server: String?, val cert: X509Certificate?)

    /** One GET without redirects (a reply must not send us to another host) and at most 64 KB of body. */
    private suspend fun get(ip: String, port: Int, tls: Boolean, path: String): Reply = withContext(Dispatchers.IO) {
        val c = URL(if (tls) "https" else "http", ip, port, path).openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS; c.instanceFollowRedirects = false
        // Devices use self-signed certificates; we only read the certificate and send no credentials.
        if (c is HttpsURLConnection) {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            }
            c.sslSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), null) }.socketFactory
            c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
        try {
            val stream = runCatching { c.inputStream }.getOrNull() ?: c.errorStream
            val body = stream?.use { it.readCapped() }?.toString(Charsets.UTF_8).orEmpty()
            Reply(body, c.getHeaderField("Server"), (c as? HttpsURLConnection)?.serverCertificates?.firstOrNull() as? X509Certificate)
        } finally { c.disconnect() }
    }

    private suspend fun web(ip: String, port: Int, tls: Boolean): List<ProbeLine> {
        val r = get(ip, port, tls, "/")
        val source = "${if (tls) "HTTPS" else "HTTP"} :$port"
        return listOfNotNull(
            r.server?.let { ProbeLine(source, ProbeField.SERVER, it.take(120)) },
            DeviceProbes.htmlTitle(r.body)?.let { ProbeLine(source, ProbeField.TITLE, it) },
        ) + (r.cert?.let { DeviceProbes.tlsLines("TLS :$port", it.subjectX500Principal.name, it.issuerX500Principal.name, it.notAfter.time) }.orEmpty())
    }

    /** Servers like SSH, FTP and SMTP greet first: read one short line. */
    private suspend fun banner(ip: String, port: Int, source: String): List<ProbeLine> = withContext(Dispatchers.IO) {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, port), 1_000); s.soTimeout = 1_000
            val buf = ByteArray(256)
            val n = s.getInputStream().read(buf)
            listOfNotNull(DeviceProbes.bannerLine(buf.copyOf(maxOf(n, 0)))?.let { ProbeLine("$source :$port", ProbeField.BANNER, it) })
        }
    }

    private suspend fun snmp(ip: String): List<ProbeLine> {
        val req = Snmp.request(Snmp.V2C, "public", Snmp.GET, 1, DeviceProbes.SNMP_OIDS)
        return DeviceProbes.snmpLines(DevProbes.snmp(ip, req, TIMEOUT_MS))
    }

    private suspend fun ipp(ip: String): List<ProbeLine> = withContext(Dispatchers.IO) {
        val c = URL("http", ip, 631, "/ipp/print").openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS; c.instanceFollowRedirects = false
        c.doOutput = true; c.requestMethod = "POST"; c.setRequestProperty("Content-Type", "application/ipp")
        try {
            c.outputStream.use { it.write(DeviceProbes.ippRequest("ipp://$ip:631/ipp/print")) }
            DeviceProbes.ippLines(c.inputStream.use { it.readCapped() })
        } finally { c.disconnect() }
    }
}

/** Reads at most 64 KB; `readNBytes(int)` needs API 33 and minSdk is 29. */
private fun java.io.InputStream.readCapped(): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(4096)
    while (out.size() < 64 * 1024) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
    return out.toByteArray()
}
