package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.DnsWire
import de.jamdevlab.noduslux.core.HostInfo
import de.jamdevlab.noduslux.core.LanNames
import de.jamdevlab.noduslux.core.NameSource
import de.jamdevlab.noduslux.core.Nbns
import de.jamdevlab.noduslux.core.Ssdp
import de.jamdevlab.noduslux.core.UpnpDesc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Finds names and services for hosts that already answered the sweep: NetBIOS, mDNS and LLMNR
 * reverse lookups per host, one mDNS browse and one SSDP search for everybody. Started by the user's scan
 * or by opening a device page; ends by itself. Results arrive through [onInfo] on the caller's dispatcher.
 */
class LanEnrich(
    private val mdns: MdnsBrowser,
    private val ssdp: SsdpSearch,
    /** MAC -> vendor name; blocking, called off the main thread. */
    private val vendorOf: (String) -> String? = { null },
) {
    suspend fun run(ips: List<String>, onInfo: (ip: String, change: (HostInfo) -> HostInfo) -> Unit) = coroutineScope {
        val wanted = ips.toSet()
        val limit = Semaphore(24)
        ips.forEach { ip ->
            launch {
                limit.withPermit {
                    launch {
                        withContext(Dispatchers.IO) { udp(ip, 137, Nbns.statusQuery(0x4E4C)) }?.let(Nbns::parse)?.let { r ->
                            val vendor = r.mac?.let { m -> withContext(Dispatchers.IO) { runCatching { vendorOf(m) }.getOrNull() } }
                            onInfo(ip) { it.copy(names = r.name?.let { n -> it.names + (NameSource.NETBIOS to n) } ?: it.names, mac = r.mac ?: it.mac, vendor = vendor ?: it.vendor) }
                        }
                    }
                    launch { reverse(ip, 5353, unicast = true)?.let { n -> onInfo(ip) { it.copy(names = it.names + (NameSource.MDNS to n)) } } }
                    launch { reverse(ip, 5355, unicast = false)?.let { n -> onInfo(ip) { it.copy(names = it.names + (NameSource.LLMNR to n)) } } }
                }
            }
        }
        launch {
            // Diagnosis, not monitoring: the browse ends by itself.
            withTimeoutOrNull(8_000) {
                mdns.discover().collect { s ->
                    val host = s.host?.takeIf { it in wanted } ?: return@collect
                    onInfo(host) { it.copy(mdns = it.mdns.filterNot { o -> o.name == s.name && o.type == s.type } + s) }
                }
            }
        }
        launch { upnp(wanted, onInfo) }
    }

    private suspend fun CoroutineScope.upnp(wanted: Set<String>, onInfo: (String, (HostInfo) -> HostInfo) -> Unit) {
        val fetched = mutableSetOf<String>()
        ssdp.search().collect { (ip, text) ->
            if (ip !in wanted) return@collect
            val h = Ssdp.parse(text)
            h["ST"]?.let { st -> onInfo(ip) { it.copy(upnpTypes = (it.upnpTypes + st).distinct()) } }
            val loc = h["LOCATION"] ?: return@collect
            // Only the host's own description: a reply must not make us fetch some other address.
            if (URL(loc).host != ip || !fetched.add(loc)) return@collect
            launch { description(loc)?.let { u -> onInfo(ip) { it.copy(upnp = u) } } }
        }
    }

    private suspend fun description(location: String) = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(location).openConnection() as HttpURLConnection
            c.connectTimeout = 1500; c.readTimeout = 1500
            try {
                val buf = ByteArray(64 * 1024)
                val n = c.inputStream.use { it.read(buf) }
                UpnpDesc.parse(String(buf, 0, maxOf(n, 0), Charsets.UTF_8))
            } finally { c.disconnect() }
        }.getOrNull()
    }

    /** PTR query for the host's own address, sent to the host itself (mDNS 5353 answers unicast to a non-5353 source port). */
    private suspend fun reverse(ip: String, port: Int, unicast: Boolean): String? = withContext(Dispatchers.IO) {
        val name = DnsWire.reverseName(ip) ?: return@withContext null
        udp(ip, port, DnsWire.query(0x4E4C, name, DnsWire.PTR, unicast))
            ?.let(DnsWire::parse)?.firstOrNull { it.type == DnsWire.PTR }?.text?.let(LanNames::clean)?.takeIf { it.isNotEmpty() }
    }

    private fun udp(ip: String, port: Int, payload: ByteArray, timeoutMs: Int = 900): ByteArray? = runCatching {
        DatagramSocket().use { s ->
            s.soTimeout = timeoutMs
            s.send(DatagramPacket(payload, payload.size, InetAddress.getByName(ip), port))
            val buf = ByteArray(2048)
            val p = DatagramPacket(buf, buf.size)
            s.receive(p)
            buf.copyOf(p.length)
        }
    }.getOrNull()
}
