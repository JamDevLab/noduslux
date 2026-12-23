package de.jamdevlab.noduslux.ui

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.jamdevlab.noduslux.core.OuiResult
import de.jamdevlab.noduslux.data.OuiAsset
import de.jamdevlab.noduslux.net.LanEnrich
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.data.ProfileStore
import de.jamdevlab.noduslux.data.SettingsStore
import de.jamdevlab.noduslux.data.WolStore
import de.jamdevlab.noduslux.net.MdnsBrowser
import de.jamdevlab.noduslux.net.SsdpSearch
import de.jamdevlab.noduslux.net.NetworkSource
import de.jamdevlab.noduslux.net.LinkReader
import de.jamdevlab.noduslux.net.BeaconAdvertiser
import de.jamdevlab.noduslux.net.BleScanner
import de.jamdevlab.noduslux.net.CellReader
import de.jamdevlab.noduslux.net.VpnReader
import de.jamdevlab.noduslux.net.WifiScanner

/** Where the user is. The back stack lives in the ViewModel, so it survives rotation. */
sealed interface Screen {
    data object Home : Screen
    data object EditTiles : Screen
    data object AllTools : Screen
    data object Settings : Screen
    data class Tool(val id: ToolId, val target: String? = null) : Screen
    /** A device from the scan, by IP (Android hides MAC addresses). */
    data class Device(val ip: String) : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val settings = SettingsStore(app)
    val profiles = ProfileStore(app)
    private val wolStore = WolStore(app)
    val network = NetworkSource(app)

    val backStack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = backStack.last()

    fun open(screen: Screen) {
        // A target from another screen (gateway, scanned device) is applied once here, not in the
        // composable, so rotating the phone does not restart the tool.
        // Scanning and sending do not run side by side.
        if (screen is Screen.Tool && (screen.id == ToolId.BEACON || screen.id == ToolId.TRACKER)) ble.stop()
        if (screen is Screen.Tool && screen.target != null) when (screen.id) {
            ToolId.PING -> { ping.host = screen.target; ping.start() }
            ToolId.PORTS -> { ports.host = screen.target; ports.start() }
            ToolId.DNS -> { dns.query = screen.target; dns.start() }
            ToolId.TRACE -> { trace.host = screen.target; trace.start() }
            // Expert tools: prefill only, the user starts them.
            ToolId.MTU -> mtu.host = screen.target
            ToolId.TLS -> tls.target = screen.target
            ToolId.HTTP -> http.onUrl(screen.target)
            ToolId.WHOIS -> whois.query = screen.target
            ToolId.IPERF -> iperf.host = screen.target
            // The GATT screen connects itself once it has the permission.
            ToolId.GATT -> { ble.stop(); gatt.stop(); gatt.target = screen.target; gatt.name = ble.devices[screen.target]?.name }
            else -> Unit
        }
        backStack.add(screen)
    }

    /** Returns false when already on the home screen, so the system can close the app. */
    fun back(): Boolean {
        if (backStack.size <= 1) return false
        val left = backStack.removeAt(backStack.lastIndex)
        if (left is Screen.Tool) leave(left.id)
        return true
    }

    /** Bottom bar: switching tabs leaves every open tool, so each one stops. */
    fun selectTab(root: Screen) {
        backStack.forEach { if (it is Screen.Tool) leave(it.id) }
        backStack.clear()
        backStack.add(root)
    }

    /** LAN/Bluetooth segment on the devices screen: replaces the screen instead of stacking it. */
    fun switchTo(id: ToolId) {
        val left = backStack.removeAt(backStack.lastIndex)
        if (left is Screen.Tool) leave(left.id)
        backStack.add(Screen.Tool(id))
    }

    val ping = PingController(viewModelScope)
    val ports = PortController(viewModelScope)
    val dns = DnsController(viewModelScope)
    val wol = WolController(viewModelScope, wolStore)
    val scan = ScanController(viewModelScope, profiles, LanEnrich(MdnsBrowser(app), SsdpSearch(app)) { mac ->
        (OuiAsset.get(app).lookup(mac) as? OuiResult.Vendor)?.name
    })
    val wifi = WifiController(viewModelScope, WifiScanner(app))
    val ble = BleController(viewModelScope, BleScanner(app))
    val gatt = GattController(viewModelScope, app)
    val beacon = BeaconController(viewModelScope, BeaconAdvertiser(app))
    val tracker = TrackerController(viewModelScope, BleScanner(app), app)

    /** From the tracker list to the radar and RSSI chart of the BLE tool, in "find" mode for this address. */
    fun findInRadar(address: String) {
        switchTo(ToolId.BLE)
        ble.selected = address; ble.finding = true; ble.start()
    }
    private val cellReader = CellReader(app)
    val cell = CellController(cellReader)
    val cellOperator: String? get() = cellReader.operatorName
    val vpn = VpnController(viewModelScope, VpnReader(app))
    val trace = TraceController(viewModelScope) { network.read().dns }
    private val links = LinkReader(app)
    val ipv6 = Ipv6Controller(viewModelScope, links::ipv6)
    val captive = CaptiveController(viewModelScope, links::captiveFlags)
    val dnsLeak = DnsLeakController(viewModelScope, links::dns)
    val ntp = NtpController(viewModelScope)
    val roaming = RoamingController(viewModelScope, WifiScanner(app))
    val module = ModuleController(viewModelScope, app)
    val mtu = MtuController(viewModelScope)
    val tls = TlsController(viewModelScope)
    val http = HttpController(viewModelScope)
    val mdns = MdnsController(viewModelScope, MdnsBrowser(app))
    val ssdp = SsdpController(viewModelScope, SsdpSearch(app))
    val tcp = TcpController(viewModelScope)
    val whois = WhoisController(viewModelScope)
    val publicIp = PublicIpController(viewModelScope)
    val dnsBench = DnsBenchController(viewModelScope) { network.read().dns }
    val speed = SpeedController(viewModelScope, settings.settings.value.speedProvider) { id -> settings.update { it.copy(speedProvider = id) } }
    val iperf = IperfController(viewModelScope)
    val mqtt = MqttController(viewModelScope)
    val snmp = SnmpController(viewModelScope)
    val fritz = FritzController(viewModelScope, profiles)
    val igd = IgdController(viewModelScope, SsdpSearch(app))

    /**
     * Diagnosis only: leaving a tool stops what it was doing. Device and port scans are the exception:
     * the user started them and they end by themselves, so they may finish while another screen is open.
     */
    private fun leave(id: ToolId) {
        if (id != ToolId.SCAN && id != ToolId.PORTS) controllerOf(id)?.stop()
    }

    private fun controllerOf(id: ToolId): Stoppable? = when (id) {
        ToolId.PING -> ping
        ToolId.PORTS -> ports
        ToolId.DNS -> dns
        ToolId.WOL -> wol
        ToolId.SCAN -> scan
        ToolId.IPCALC -> null
        ToolId.WIFI -> wifi
        ToolId.BLE -> ble
        ToolId.GATT -> gatt
        ToolId.BEACON -> beacon
        ToolId.TRACKER -> tracker
        ToolId.CELL -> cell
        ToolId.VPN -> vpn
        ToolId.TRACE -> trace
        ToolId.MTU -> mtu
        ToolId.TLS -> tls
        ToolId.HTTP -> http
        ToolId.MDNS -> mdns
        ToolId.SSDP -> ssdp
        ToolId.TCP -> tcp
        ToolId.MODULE -> module
        ToolId.WHOIS -> whois
        ToolId.PUBLIC_IP -> publicIp
        ToolId.DNSBENCH -> dnsBench
        ToolId.SPEEDTEST -> speed
        ToolId.IPERF -> iperf
        ToolId.MQTT -> mqtt
        ToolId.SNMP -> snmp
        ToolId.FRITZ -> fritz
        ToolId.IGD -> igd
        ToolId.IPV6 -> ipv6
        ToolId.CAPTIVE -> captive
        ToolId.DNSLEAK -> dnsLeak
        ToolId.NTP -> ntp
        ToolId.ROAMING -> roaming
    }
}

interface Stoppable { fun stop() }
