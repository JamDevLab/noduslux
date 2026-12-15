package de.jamdevlab.noduslux.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import de.jamdevlab.noduslux.core.MdnsService
import de.jamdevlab.noduslux.core.MdnsTypes
import de.jamdevlab.noduslux.core.Ssdp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.Executor

/** Bonjour / mDNS browsing of a fixed list of common service types; stops when the flow is cancelled. */
class MdnsBrowser(context: Context) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)

    fun discover(): Flow<MdnsService> = callbackFlow {
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listeners = MdnsTypes.BROWSE.map { type ->
            object : NsdManager.DiscoveryListener {
                override fun onServiceFound(serviceInfo: NsdServiceInfo) { found.trySend(serviceInfo) }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }.also { runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, it) } }
        }
        // Resolving one service at a time: before Android 14 only one resolve may run.
        launch { for (info in found) trySend(resolve(info)) }
        awaitClose {
            listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
            found.close()
        }
    }

    private suspend fun resolve(info: NsdServiceInfo): MdnsService {
        val resolved = withTimeoutOrNull(5_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) resolveModern(info) else resolveLegacy(info)
        }
        val host = resolved?.let(::address)
        val txt = resolved?.attributes.orEmpty().mapNotNull { (k, v) -> v?.let { k to String(it, Charsets.UTF_8) } }.toMap()
        return MdnsService(info.serviceName, MdnsTypes.normalize(info.serviceType), host, resolved?.port ?: 0, txt)
    }

    private fun address(info: NsdServiceInfo): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            (info.hostAddresses.firstOrNull { it is Inet4Address } ?: info.hostAddresses.firstOrNull())?.hostAddress
        } else {
            @Suppress("DEPRECATION") info.host?.hostAddress
        }

    @android.annotation.SuppressLint("NewApi")
    private suspend fun resolveModern(info: NsdServiceInfo): NsdServiceInfo? {
        val done = CompletableDeferred<NsdServiceInfo?>()
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) { done.complete(null) }
            // Wait for an update that carries an address.
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) { if (serviceInfo.hostAddresses.isNotEmpty()) done.complete(serviceInfo) }
            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        nsd.registerServiceInfoCallback(info, Executor { it.run() }, callback)
        return try { done.await() } finally { runCatching { nsd.unregisterServiceInfoCallback(callback) } }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveLegacy(info: NsdServiceInfo): NsdServiceInfo? {
        val done = CompletableDeferred<NsdServiceInfo?>()
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { done.complete(null) }
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) { done.complete(serviceInfo) }
        })
        return done.await()
    }
}

/** One SSDP M-SEARCH per search target ("ssdp:all" by default); yields (sender IP, reply text) for 5 s. The multicast lock is held only meanwhile. */
class SsdpSearch(context: Context) {
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    fun search(targets: List<String> = listOf("ssdp:all")): Flow<Pair<String, String>> = flow {
        val lock = wifi.createMulticastLock("noduslux-ssdp").apply { setReferenceCounted(false); acquire() }
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 500
                targets.forEach { st ->
                    val message = Ssdp.search(st).toByteArray()
                    socket.send(DatagramPacket(message, message.size, InetAddress.getByName("239.255.255.250"), 1900))
                }
                val end = System.nanoTime() + 5_000_000_000L
                val buf = ByteArray(2048)
                while (System.nanoTime() < end) {
                    currentCoroutineContext().ensureActive()
                    val packet = DatagramPacket(buf, buf.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                    emit(packet.address.hostAddress!! to String(packet.data, 0, packet.length))
                }
            }
        } finally {
            lock.release()
        }
    }.flowOn(Dispatchers.IO)
}
