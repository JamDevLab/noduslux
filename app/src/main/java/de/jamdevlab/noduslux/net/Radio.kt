package de.jamdevlab.noduslux.net

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult as BleScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.core.util.isNotEmpty
import de.jamdevlab.noduslux.core.BeaconKind
import de.jamdevlab.noduslux.core.Band
import de.jamdevlab.noduslux.core.Ble
import de.jamdevlab.noduslux.core.BleDevice
import de.jamdevlab.noduslux.core.BleNames
import de.jamdevlab.noduslux.core.VpnAnalysis
import de.jamdevlab.noduslux.core.VpnRouting
import de.jamdevlab.noduslux.core.RoamLog
import de.jamdevlab.noduslux.core.RoamSample
import de.jamdevlab.noduslux.core.RoamingIe
import de.jamdevlab.noduslux.core.RoamingSupport
import de.jamdevlab.noduslux.core.WifiAnalysis
import de.jamdevlab.noduslux.core.WifiNet
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import android.net.RouteInfo
import java.net.Inet6Address

/** Wi-Fi scans. Android throttles them to 4 per 2 minutes per app; cached results still arrive. */
class WifiScanner(context: Context) {
    private val app = context.applicationContext
    private val wifi = app.getSystemService(WifiManager::class.java)

    val isWifiEnabled get() = wifi.isWifiEnabled

    /** Scan results stay empty while the system location switch is off, whatever the permissions. */
    val isLocationOn get() = app.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    /** Bands the radio can use; bands with results are added by the caller (the flags can be wrong on some phones). */
    val supportedBands: Set<Band> get() = buildSet {
        add(Band.GHZ_2_4)
        if (wifi.is5GHzBandSupported) add(Band.GHZ_5)
        if (Build.VERSION.SDK_INT >= 30 && wifi.is6GHzBandSupported) add(Band.GHZ_6)
    }

    /**
     * Emits the cached results at once, then again after every scan and every [POLL_MS]: when Android throttles
     * startScan (it returns false and sends no broadcast) the system's own scans still update the cache.
     */
    @Suppress("DEPRECATION") // startScan is deprecated but still the only way to ask for fresh results.
    @SuppressLint("MissingPermission") // Callers check the permission first.
    fun scan(): Flow<List<WifiNet>> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { trySend(results()) }
        }
        // A system broadcast, so the flag does not matter; API 34+ wants one to be stated anyway.
        ContextCompat.registerReceiver(app, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_EXPORTED)
        trySend(results())
        // The return value is ignored on purpose: false only means "throttled", the cached results are already sent.
        wifi.startScan()
        val poll = launch { while (true) { delay(POLL_MS); trySend(results()) } }
        awaitClose { poll.cancel(); app.unregisterReceiver(receiver) }
    }

    @SuppressLint("MissingPermission")
    // scanResults can be null on some devices (and in Robolectric) despite the annotation.
    fun results(): List<WifiNet> = (wifi.scanResults as List<ScanResult>?).orEmpty().map { r ->
        val width = when (r.channelWidth) {
            ScanResult.CHANNEL_WIDTH_40MHZ -> 40
            ScanResult.CHANNEL_WIDTH_80MHZ -> 80
            ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            else -> if (Build.VERSION.SDK_INT >= 33 && r.channelWidth == ScanResult.CHANNEL_WIDTH_320MHZ) 320 else 20
        }
        val center = if (width > 20 && r.centerFreq0 > 0) r.centerFreq0 else r.frequency
        @Suppress("DEPRECATION")
        val ssid = (if (Build.VERSION.SDK_INT >= 33) r.wifiSsid?.toString()?.removeSurrounding("\"") else r.SSID)
            ?.takeIf { it.isNotBlank() }
        val age = (SystemClock.elapsedRealtime() - r.timestamp / 1000).coerceAtLeast(0)
        WifiNet(ssid, r.BSSID ?: "", r.level, r.frequency, center, width, WifiAnalysis.securityOf(r.capabilities ?: ""), age, roamingOf(r))
    }.sortedByDescending { it.rssi }

    private fun roamingOf(r: ScanResult): RoamingSupport? {
        if (Build.VERSION.SDK_INT < 30) return null
        val ies = r.informationElements.orEmpty().filter { it.id != 255 }.map { it.id to ByteArray(it.bytes.remaining()).also { b -> it.bytes.duplicate().get(b) } }
        // No elements at all means the system hides them (not a scan with beacon data), so "unknown" rather than "none".
        return if (ies.isEmpty()) null else RoamingIe.parse(ies)
    }

    /** The current connection; bssid is null when not connected or when the location permission hides it. */
    @Suppress("DEPRECATION")
    fun sample(): RoamSample {
        val i = wifi.connectionInfo
        val b = i?.bssid?.takeIf { it != RoamLog.NO_BSSID }
        val now = System.currentTimeMillis()
        return if (i == null || b == null) RoamSample(now, null, null) else RoamSample(now, b, i.rssi, i.linkSpeed.takeIf { it > 0 }, i.frequency.takeIf { it > 0 })
    }

    @Suppress("DEPRECATION")
    fun connectedBssid(): String? = wifi.connectionInfo?.bssid?.takeIf { it != "02:00:00:00:00:00" }
}

private const val POLL_MS = 5_000L

class BleScanner(context: Context) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    val isAvailable get() = adapter != null
    val isEnabled get() = adapter?.isEnabled == true

    @SuppressLint("MissingPermission") // Callers check BLUETOOTH_SCAN (31+) or location (29/30) first.
    fun scan(): Flow<BleDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner ?: run { close(); return@callbackFlow }
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, r: BleScanResult) { trySend(r.toDevice()) }
            override fun onBatchScanResults(results: MutableList<BleScanResult>) { results.forEach { trySend(it.toDevice()) } }
            override fun onScanFailed(errorCode: Int) { close(IllegalStateException("BLE scan failed ($errorCode)")) }
        }
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    @SuppressLint("MissingPermission")
    private fun BleScanResult.toDevice(): BleDevice {
        val record = scanRecord
        val manufacturer = record?.manufacturerSpecificData
        val companyId = if (manufacturer != null && manufacturer.isNotEmpty()) manufacturer.keyAt(0) else null
        val uuids = record?.serviceUuids.orEmpty().map { it.toString().lowercase() }
        return BleDevice(
            address = device.address,
            name = record?.deviceName ?: runCatching { device.name }.getOrNull(),
            rssi = rssi,
            company = companyId?.let { BleNames.company(it) ?: "0x%04X".format(it) },
            txPower = record?.txPowerLevel?.takeIf { it != Int.MIN_VALUE && it in -100..20 },
            connectable = Build.VERSION.SDK_INT < 26 || isConnectable,
            lastSeen = System.currentTimeMillis(),
            kind = Ble.beaconKind(companyId, companyId?.let { manufacturer?.get(it) }, uuids),
            companyId = companyId,
            serviceUuids = uuids,
            appearance = record?.bytes?.let { Ble.appearanceOf(it) },
            raw = record?.bytes,
        )
    }
}

data class CellReading(
    val tech: String,
    val registered: Boolean,
    val operator: String?,
    val rsrpOrRssi: Int?,
    val rsrq: Int?,
    val sinr: Int?,
    val bands: List<Int>,
    val channel: Int?,
    val pci: Int?,
    val area: Long?,
    val cellId: Long?,
)

class CellReader(context: Context) {
    private val tm = context.getSystemService(TelephonyManager::class.java)

    val operatorName: String? get() = tm.networkOperatorName?.takeIf { it.isNotBlank() }
    val hasTelephony get() = tm.phoneType != TelephonyManager.PHONE_TYPE_NONE

    /** Needs ACCESS_FINE_LOCATION: Android treats cell IDs as location data. */
    @SuppressLint("MissingPermission")
    fun read(): List<CellReading> = tm.allCellInfo.orEmpty().mapNotNull(::toReading)
        .sortedWith(compareByDescending<CellReading> { it.registered }.thenByDescending { it.rsrpOrRssi ?: -200 })

    private fun valid(v: Int) = v.takeIf { it != CellInfo.UNAVAILABLE && it != Int.MAX_VALUE }

    private fun toReading(info: CellInfo): CellReading? = when (info) {
        is CellInfoNr -> {
            val id = info.cellIdentity as android.telephony.CellIdentityNr
            val s = info.cellSignalStrength as CellSignalStrengthNr
            CellReading("5G NR", info.isRegistered, id.operatorAlphaLong?.toString(), valid(s.ssRsrp)?.let { -kotlin.math.abs(it) },
                valid(s.ssRsrq)?.let { -kotlin.math.abs(it) }, valid(s.ssSinr), if (Build.VERSION.SDK_INT >= 30) id.bands.toList() else emptyList(), valid(id.nrarfcn), valid(id.pci),
                valid(id.tac)?.toLong(), id.nci.takeIf { it != CellInfo.UNAVAILABLE_LONG && it != Long.MAX_VALUE })
        }
        is CellInfoLte -> {
            val id = info.cellIdentity
            val s = info.cellSignalStrength
            CellReading("LTE", info.isRegistered, id.operatorAlphaLong?.toString(), valid(s.rsrp), valid(s.rsrq), valid(s.rssnr),
                if (Build.VERSION.SDK_INT >= 30) id.bands.toList() else emptyList(), valid(id.earfcn), valid(id.pci),
                valid(id.tac)?.toLong(), valid(id.ci)?.toLong())
        }
        is CellInfoWcdma -> {
            val id = info.cellIdentity
            CellReading("UMTS", info.isRegistered, id.operatorAlphaLong?.toString(), valid(info.cellSignalStrength.dbm), null, null,
                emptyList(), valid(id.uarfcn), valid(id.psc), valid(id.lac)?.toLong(), valid(id.cid)?.toLong())
        }
        is CellInfoGsm -> {
            val id = info.cellIdentity
            CellReading("GSM", info.isRegistered, id.operatorAlphaLong?.toString(), valid(info.cellSignalStrength.dbm), null, null,
                emptyList(), valid(id.arfcn), null, valid(id.lac)?.toLong(), valid(id.cid)?.toLong())
        }
        else -> null
    }
}

data class VpnStatus(
    val active: Boolean,
    val interfaceName: String? = null,
    val addresses: List<String> = emptyList(),
    val dns: List<String> = emptyList(),
    val routes: List<String> = emptyList(),
    val routing: VpnRouting? = null,
    val ipv6Leak: Boolean = false,
    /** A public IPv6 address of the real connection, visible to servers when IPv6 bypasses the tunnel. */
    val leakedIpv6: String? = null,
    val underlying: String? = null,
)

/** Reads the VPN network the system reports. The VPN app itself is not visible to other apps. */
class VpnReader(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    fun read(): VpnStatus {
        @Suppress("DEPRECATION") // allNetworks: the simplest way to see both the tunnel and the real link.
        val networks = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
        val vpn = networks.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } ?: return VpnStatus(false)
        val lp = cm.getLinkProperties(vpn.first)
        val real = networks.firstOrNull { !it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
        val realLp = real?.let { cm.getLinkProperties(it.first) }
        // Android 13+ lists routes the VPN excluded (e.g. the local network) as THROW routes: they bypass the tunnel.
        val routes = lp?.routes.orEmpty()
            .filter { Build.VERSION.SDK_INT < 33 || it.type == RouteInfo.RTN_UNICAST }
            .map { it.destination.toString() }
        val routing = VpnAnalysis.routing(routes)
        val realV6 = realLp?.linkAddresses.orEmpty().map { it.address }.firstOrNull { a ->
            a is Inet6Address && !a.isLinkLocalAddress && !a.isSiteLocalAddress && !a.isLoopbackAddress && (a.address[0].toInt() and 0xFE) != 0xFC
        }
        val realHasV6 = realV6 != null
        return VpnStatus(
            active = true,
            interfaceName = lp?.interfaceName,
            addresses = lp?.linkAddresses.orEmpty().map { it.toString() },
            dns = lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress },
            routes = routes,
            routing = routing,
            ipv6Leak = VpnAnalysis.ipv6Leak(routing, realHasV6),
            leakedIpv6 = realV6?.hostAddress?.substringBefore('%'),
            underlying = real?.second?.let {
                when {
                    it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                    it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                    it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                    else -> null
                }
            },
        )
    }
}
