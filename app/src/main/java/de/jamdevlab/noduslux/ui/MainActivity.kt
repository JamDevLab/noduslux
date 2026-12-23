package de.jamdevlab.noduslux.ui

import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.summarize
import de.jamdevlab.noduslux.data.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.net.NetworkSnapshot
import de.jamdevlab.noduslux.ui.theme.NodusLuxTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by vm.settings.settings.collectAsStateWithLifecycle()
            NodusLuxTheme(mode = settings.themeMode, dynamicColor = settings.dynamicColor) {
                App(vm)
            }
        }
        if (savedInstanceState == null) openFromWidget(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromWidget(intent)
    }

    private fun openFromWidget(intent: Intent) {
        if (intent.action != QuickWidget.ACTION_OPEN_TOOL) return
        val tool = ToolId.entries.firstOrNull { it.key == intent.getStringExtra(QuickWidget.EXTRA_TOOL) } ?: return
        // Tab roots open as their tab, every other tool on top of the overview.
        if (tool == ToolId.SCAN || tool == ToolId.BLE) vm.selectTab(Screen.Tool(tool))
        else { vm.selectTab(Screen.Home); vm.open(Screen.Tool(tool)) }
    }
}

@Composable
private fun App(vm: AppViewModel) {
    // Collected only while the app is visible: no network work in the background.
    var refresh by remember { mutableIntStateOf(0) }
    val flow = remember(refresh) { vm.network.observe() }
    val net by flow.collectAsStateWithLifecycle(initialValue = NetworkSnapshot())
    val settings by vm.settings.settings.collectAsStateWithLifecycle()
    val isRoot = vm.backStack.size == 1
    // Back on a tab root other than the overview goes to the overview, then closes the app.
    BackHandler(enabled = !isRoot || vm.current != Screen.Home) { if (!vm.back()) vm.selectTab(Screen.Home) }
    val back: () -> Unit = { vm.back() }
    val rootBack: (() -> Unit)? = if (isRoot) null else back
    // A connected module (info arrives with the handshake) earns the home card for good.
    val connected = vm.module.info != null
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(settings.tiles) { QuickWidget.refresh(appContext) }
    LaunchedEffect(connected) { if (connected && !settings.moduleSeen) vm.settings.update { it.copy(moduleSeen = true) } }

    Scaffold(
        bottomBar = { if (isRoot) BottomBar(vm.current, vm.scan.running, vm::selectTab) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        // One saved state per back stack entry: scroll position and open sections come back with the screen.
        val saved = rememberSaveableStateHolder()
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        AnimatedContent(
            targetState = vm.backStack.size to vm.current,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            transitionSpec = { screenTransition(initialState.first, targetState.first, rtl) },
            label = "screen",
        ) { (depth, screen) ->
            saved.SaveableStateProvider("$depth:$screen") { Content(vm, screen, net, settings, back, rootBack) { refresh++ } }
        }
    }
}

@Composable
private fun Content(vm: AppViewModel, screen: Screen, net: NetworkSnapshot, settings: Settings, back: () -> Unit, rootBack: (() -> Unit)?, onRefresh: () -> Unit) {
    when (screen) {
        Screen.Home -> HomeScreen(
            net = net,
            known = remember(net.profileKey, vm.scan.lastScan) { net.profileKey?.let { summarize(vm.profiles.devices(it)) } },
            tiles = settings.tiles,
            showKnown = settings.showKnownDevices,
            moduleSeen = settings.moduleSeen,
            open = vm::open,
            onRefresh = onRefresh,
        )
        Screen.EditTiles -> EditTilesScreen(settings.tiles, { t -> vm.settings.update { it.copy(tiles = t) } }, back, settings.showKnownDevices) { v -> vm.settings.update { it.copy(showKnownDevices = v) } }
        Screen.AllTools -> AllToolsScreen(vm::open, rootBack)
        Screen.Settings -> SettingsScreen(settings, vm.settings::update, back)
        is Screen.Device -> DeviceScreen(screen.ip, vm.scan, net, vm::open, back)
        is Screen.Tool -> when (screen.id) {
            ToolId.PING -> PingScreen(vm.ping, back)
            ToolId.SCAN -> ScanScreen(vm.scan, net, vm::open, rootBack)
            ToolId.PORTS -> PortsScreen(vm.ports, back)
            ToolId.DNS -> DnsScreen(vm.dns, back)
            ToolId.WOL -> WolScreen(vm.wol, net, back)
            ToolId.IPCALC -> IpCalcScreen(net, back)
            ToolId.WIFI -> WifiScreen(vm.wifi, back)
            ToolId.BLE -> BleScreen(vm.ble, vm::open, rootBack)
            ToolId.CELL -> CellScreen(vm.cell, vm.cellOperator, back)
            ToolId.VPN -> VpnScreen(vm.vpn, net.ssid, back)
            ToolId.TRACE -> TraceScreen(vm.trace, back)
            ToolId.MTU -> MtuScreen(vm.mtu, back)
            ToolId.TLS -> TlsScreen(vm.tls, back)
            ToolId.HTTP -> HttpScreen(vm.http, back)
            ToolId.MDNS -> MdnsScreen(vm.mdns, back)
            ToolId.SSDP -> SsdpScreen(vm.ssdp, back)
            ToolId.TCP -> TcpScreen(vm.tcp, back)
            ToolId.MQTT -> MqttScreen(vm.mqtt, back)
            ToolId.SNMP -> SnmpScreen(vm.snmp, back)
            ToolId.FRITZ -> FritzScreen(vm.fritz, net, back)
            ToolId.IGD -> IgdScreen(vm.igd, net.gateway, back)
            ToolId.MODULE -> ModuleScreen(vm.module, rootBack)
            ToolId.WHOIS -> WhoisScreen(vm.whois, back)
            ToolId.PUBLIC_IP -> PublicIpScreen(vm.publicIp, back)
            ToolId.DNSBENCH -> DnsBenchScreen(vm.dnsBench, back)
            ToolId.SPEEDTEST -> SpeedScreen(vm.speed, back)
            ToolId.IPERF -> IperfScreen(vm.iperf, back)
            ToolId.GATT -> GattScreen(vm.gatt, back)
            ToolId.IPV6 -> Ipv6Screen(vm.ipv6, back)
            ToolId.CAPTIVE -> CaptiveScreen(vm.captive, back)
            ToolId.DNSLEAK -> DnsLeakScreen(vm.dnsLeak, back)
            ToolId.NTP -> NtpScreen(vm.ntp, back)
            ToolId.ROAMING -> RoamingScreen(vm.roaming, back)
            ToolId.BEACON -> BeaconScreen(vm.beacon, back)
            ToolId.TRACKER -> TrackerScreen(vm.tracker, vm::findInRadar, back)
        }
    }
}

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Deeper: new screen slides in from the end; shallower: reverse; same depth (tab switch): short crossfade. */
private fun screenTransition(from: Int, to: Int, rtl: Boolean): ContentTransform {
    if (from == to) return fadeIn(tween(150, easing = Emphasized)) togetherWith fadeOut(tween(100))
    val dir = (if (to > from) 1 else -1) * (if (rtl) -1 else 1)
    return (slideInHorizontally(tween(300, easing = Emphasized)) { dir * it / 5 } + fadeIn(tween(300, easing = Emphasized))) togetherWith
        (slideOutHorizontally(tween(200, easing = Emphasized)) { -dir * it / 5 } + fadeOut(tween(200)))
}

/** Bottom bar: overview, LAN devices, Bluetooth, all tools. The ESP32 module is a card on the home screen. */
@Composable
private fun BottomBar(current: Screen, scanning: Boolean, select: (Screen) -> Unit) {
    val tool = (current as? Screen.Tool)?.id
    NavigationBar {
        listOf(
            Triple(Screen.Home, NodusIcons.Home, R.string.nav_overview) to (current == Screen.Home),
            Triple(Screen.Tool(ToolId.SCAN), NodusIcons.Lan, R.string.nav_network) to (tool == ToolId.SCAN),
            Triple(Screen.Tool(ToolId.BLE), NodusIcons.Bluetooth, R.string.nav_bluetooth) to (tool == ToolId.BLE || tool == ToolId.TRACKER),
            Triple(Screen.AllTools, NodusIcons.Grid, R.string.nav_tools) to (current == Screen.AllTools),
        ).forEach { (item, selected) ->
            val (screen, icon, label) = item
            NavigationBarItem(
                selected = selected,
                onClick = { if (!selected) select(screen) },
                icon = {
                    // A scan keeps running on other tabs; the badge says so (with text for screen readers).
                    if (screen == Screen.Tool(ToolId.SCAN) && scanning) {
                        val running = stringResource(R.string.nav_scan_running)
                        BadgedBox(badge = { Badge(Modifier.semantics { contentDescription = running }) }) { Icon(icon, null) }
                    } else Icon(icon, null)
                },
                label = { Text(stringResource(label)) },
            )
        }
    }
}
