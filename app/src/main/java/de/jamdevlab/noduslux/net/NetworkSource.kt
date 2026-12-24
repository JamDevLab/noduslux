package de.jamdevlab.noduslux.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import de.jamdevlab.noduslux.core.Ipv4
import de.jamdevlab.noduslux.core.Subnet
import de.jamdevlab.noduslux.core.channelOfFrequency
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import java.net.Inet4Address

enum class Transport { WIFI, CELLULAR, ETHERNET, NONE }

/** What the home card shows about the active connection. */
data class NetworkSnapshot(
    val transport: Transport = Transport.NONE,
    val vpn: Boolean = false,
    val ssid: String? = null,
    val rssi: Int? = null,
    val frequencyMhz: Int? = null,
    val linkSpeedMbps: Int? = null,
    val ipv4: String? = null,
    val subnet: Subnet? = null,
    val gateway: String? = null,
    val dns: List<String> = emptyList(),
) {
    val channel: Int? get() = frequencyMhz?.let(::channelOfFrequency)

    /** Stable key for the device profile of this network: the SSID, else the subnet and gateway. */
    val profileKey: String?
        get() = when {
            ssid != null -> "ssid:$ssid"
            subnet != null -> "net:$subnet@${gateway ?: "-"}"
            else -> null
        }
}

/** Reads the active network. Only runs while the UI collects it: no background work. */
class NetworkSource(context: Context) {
    private val app = context.applicationContext
    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.getSystemService(WifiManager::class.java)

    fun observe(): Flow<NetworkSnapshot> = callbackFlow {
        trySend(read())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(read()) }
            override fun onLost(network: Network) { trySend(read()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(read()) }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { trySend(read()) }
        }
        cm.registerDefaultNetworkCallback(callback)
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.conflate()

    fun read(): NetworkSnapshot {
        val network = cm.activeNetwork ?: return NetworkSnapshot()
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkSnapshot()
        val lp = cm.getLinkProperties(network)
        // With a VPN the default network is the tunnel; the underlying link decides the transport.
        val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val underlying = if (vpn) underlyingCaps() ?: caps else caps
        val transport = when {
            underlying.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
            underlying.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
            underlying.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
            else -> Transport.NONE
        }
        val linkLp = if (vpn) underlyingLp() ?: lp else lp
        val v4 = linkLp?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        val gateway = linkLp?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        @Suppress("DEPRECATION") // Still the simplest source for RSSI/SSID on API 29-36 for the connected network.
        val info = if (transport == Transport.WIFI) wifi.connectionInfo else null
        val ssid = info?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        return NetworkSnapshot(
            transport = transport,
            vpn = vpn,
            ssid = ssid,
            rssi = info?.rssi?.takeIf { it in -120..0 },
            frequencyMhz = info?.frequency?.takeIf { it > 0 },
            linkSpeedMbps = info?.linkSpeed?.takeIf { it > 0 },
            ipv4 = v4?.address?.hostAddress,
            subnet = v4?.let { la -> Ipv4.parse(la.address.hostAddress ?: "")?.let { Subnet(it, la.prefixLength) } },
            gateway = gateway,
            dns = lp?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty(),
        )
    }

    /** Mobile data can stay up next to Wi-Fi; Android then uses the other one. */
    private fun underlyingNetwork(): Network? = cm.allNetworks.filter { n ->
        val c = cm.getNetworkCapabilities(n) ?: return@filter false
        !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.minByOrNull { if (cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) 1 else 0 }

    private fun underlyingCaps() = underlyingNetwork()?.let { cm.getNetworkCapabilities(it) }
    private fun underlyingLp() = underlyingNetwork()?.let { cm.getLinkProperties(it) }
}
