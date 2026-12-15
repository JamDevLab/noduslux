package de.jamdevlab.noduslux.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import de.jamdevlab.noduslux.core.AsnInfo
import de.jamdevlab.noduslux.core.Captive
import de.jamdevlab.noduslux.core.Cymru
import de.jamdevlab.noduslux.core.DnsLeak
import de.jamdevlab.noduslux.core.DnsPacket
import de.jamdevlab.noduslux.core.Ipv6Check
import de.jamdevlab.noduslux.core.NtpResult
import de.jamdevlab.noduslux.core.Sntp
import de.jamdevlab.noduslux.core.V6Address
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.random.Random

/** IPv6 side of the active link. [vpn]: the values come from the connection under the VPN. */
data class Ipv6Info(
    val addresses: List<V6Address> = emptyList(),
    val defaultRoute: Boolean = false,
    val dns: List<String> = emptyList(),
    val vpn: Boolean = false,
)

/** DNS servers the system hands to apps; [vpn] lists the ones of a VPN network, [privateDns] the DoT host name if set. */
data class DnsConfig(
    val network: List<String> = emptyList(),
    val vpn: List<String> = emptyList(),
    val vpnActive: Boolean = false,
    val privateDns: String? = null,
)

/** What Android itself thinks of the active network. */
data class CaptiveFlags(val captivePortal: Boolean, val validated: Boolean)

data class CaptiveHttp(val code: Int?, val location: String?)

data class V6Reach(val connected: Boolean, val connectMs: Double?, val publicIp: String?)

/** Reads LinkProperties and capabilities on demand; nothing is observed in the background. */
class LinkReader(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    @Suppress("DEPRECATION") // allNetworks: the simplest way to see both the tunnel and the real link.
    private fun networks() = cm.allNetworks.mapNotNull { n ->
        val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
        Triple(n, caps, cm.getLinkProperties(n))
    }

    private fun isVpn(c: NetworkCapabilities) = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

    fun ipv6(): Ipv6Info {
        val all = networks()
        val active = cm.activeNetwork
        val vpn = all.any { it.first == active && isVpn(it.second) }
        val lp: LinkProperties = (if (vpn) all.firstOrNull { !isVpn(it.second) && it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }?.third else all.firstOrNull { it.first == active }?.third)
            ?: return Ipv6Info(vpn = vpn)
        val addresses = lp.linkAddresses.mapNotNull { la ->
            val a = la.address as? Inet6Address ?: return@mapNotNull null
            V6Address(
                a.hostAddress!!.substringBefore('%'), Ipv6Check.scope(a.address), la.prefixLength,
                // IFA_F_TEMPORARY (0x01) from <linux/if_addr.h>, the privacy-extension flag.
                temporary = la.flags and 0x01 != 0, eui64 = Ipv6Check.isEui64(a.address),
            )
        }
        return Ipv6Info(
            addresses,
            lp.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address },
            lp.dnsServers.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress?.substringBefore('%') },
            vpn,
        )
    }

    fun dns(): DnsConfig {
        val all = networks()
        val active = cm.activeNetwork
        fun servers(lp: LinkProperties?) = lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress?.substringBefore('%') }
        val vpn = all.filter { isVpn(it.second) }
        val activeLp = all.firstOrNull { it.first == active }?.third
        return DnsConfig(
            network = servers(activeLp),
            vpn = vpn.flatMap { servers(it.third) }.distinct(),
            vpnActive = vpn.isNotEmpty(),
            privateDns = activeLp?.privateDnsServerName,
        )
    }

    fun captiveFlags(): CaptiveFlags? {
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return null
        return CaptiveFlags(
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
    }
}

/** Network actions of the check tools. Each call is one user action and ends by itself. */
object CheckProbes {
    private fun nanos() = System.nanoTime()

    /** One GET without following redirects: a captive portal answers with its own page or a redirect. */
    suspend fun captive(): CaptiveHttp = withContext(Dispatchers.IO) {
        try {
            val c = URL(Captive.PROBE_URL).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 5_000; c.readTimeout = 5_000
            try { CaptiveHttp(c.responseCode, c.getHeaderField("Location")) } finally { c.disconnect() }
        } catch (_: IOException) { CaptiveHttp(null, null) }
    }

    private const val V6_HOST = "2606:4700:4700::1111" // Cloudflare, a literal so no DNS is involved

    /** TCP connect to a public IPv6 literal, then Cloudflare's trace page for the address the internet sees. */
    suspend fun ipv6Reach(): V6Reach = withContext(Dispatchers.IO) {
        val t0 = nanos()
        val connected = try {
            Socket().use { it.connect(InetSocketAddress(InetAddress.getByName(V6_HOST), 443), 4_000) }; true
        } catch (_: IOException) { false }
        val ms = (nanos() - t0) / 1e6
        V6Reach(connected, if (connected) ms else null, if (connected) NetProbes.publicIp(ipv6 = true)?.ip else null)
    }

    /** Resolves unique names under the test domain through the system resolver, then asks the test server who contacted it. */
    suspend fun dnsLeak(id: String, onResolved: () -> Unit): String = withContext(Dispatchers.IO) {
        for (name in DnsLeak.names(id)) {
            // The name does not need to exist; the resolver contacting the test server is the point.
            try { InetAddress.getAllByName(name) } catch (_: IOException) { }
            onResolved()
        }
        val c = URL(DnsLeak.url(id)).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 8_000
        try { c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { c.disconnect() }
    }

    /** One SNTP exchange, or null when the server does not answer properly. */
    suspend fun ntp(host: String): NtpResult? = withContext(Dispatchers.IO) {
        try {
            DatagramSocket().use { s ->
                s.soTimeout = 3_000
                val t1 = System.currentTimeMillis()
                val tick = nanos()
                val req = Sntp.request(t1)
                s.send(DatagramPacket(req, req.size, InetAddress.getByName(host), 123))
                val p = DatagramPacket(ByteArray(128), 128)
                s.receive(p)
                // Wall clock at t1, monotonic clock for the round trip: a clock change in between cannot distort the delay.
                Sntp.parse(p.data.copyOf(p.length), t1, t1 + (nanos() - tick) / 1e6)
            }
        } catch (_: IOException) { null }
    }

    /** Texts of the TXT records for [name], asked from [server] over UDP; null on timeout or error. */
    suspend fun dnsTxt(server: String, name: String): List<String>? = withContext(Dispatchers.IO) {
        try {
            DatagramSocket().use { s ->
                s.soTimeout = 2_000
                val id = Random.nextInt(65536)
                val q = DnsPacket.query(id, name, type = 16)
                s.send(DatagramPacket(q, q.size, InetAddress.getByName(server), 53))
                val p = DatagramPacket(ByteArray(1500), 1500)
                s.receive(p)
                val data = p.data.copyOf(p.length)
                if (DnsPacket.answered(DnsPacket.parse(data), id)) DnsPacket.txtAnswers(data) else null
            }
        } catch (_: IOException) { null }
    }
}

/**
 * IP to AS lookups through the Team Cymru DNS service, asked from the system's own DNS servers.
 * The AS name is cached; after a first total failure the rest is skipped so a blocked TXT query cannot slow a trace down.
 */
class AsnLookup(private val servers: List<String>) {
    private val names = HashMap<Int, String?>()
    private var broken = servers.isEmpty()

    /** Null when no server answered at all (as opposed to an answer without records). */
    private suspend fun txt(name: String): List<String>? {
        for (server in servers) withTimeoutOrNull(2_500) { CheckProbes.dnsTxt(server, name) }?.let { return it }
        return null
    }

    suspend fun lookup(ip: String): AsnInfo? {
        val query = Cymru.originName(ip) ?: return null
        if (broken) return null
        val answer = txt(query)
        if (answer == null) { broken = true; return null }
        val origin = answer.firstOrNull()?.let(Cymru::parseOrigin) ?: return null
        val name = names.getOrPut(origin.asn) { txt(Cymru.asnName(origin.asn))?.firstOrNull()?.let(Cymru::parseName) }
        return origin.copy(name = name)
    }
}
