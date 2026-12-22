package de.jamdevlab.noduslux.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import de.jamdevlab.noduslux.core.DeviceView
import de.jamdevlab.noduslux.core.HostInfo
import de.jamdevlab.noduslux.core.MdnsService
import de.jamdevlab.noduslux.core.ProbeField
import de.jamdevlab.noduslux.core.UpnpInfo
import de.jamdevlab.noduslux.core.KnownDevice
import de.jamdevlab.noduslux.core.PingReply
import de.jamdevlab.noduslux.core.PingStats
import de.jamdevlab.noduslux.core.Subnet
import de.jamdevlab.noduslux.core.TileConfig
import de.jamdevlab.noduslux.core.Ipv4
import de.jamdevlab.noduslux.core.DeviceSummary
import de.jamdevlab.noduslux.core.Band
import de.jamdevlab.noduslux.core.Security
import de.jamdevlab.noduslux.core.Tunnel
import de.jamdevlab.noduslux.core.VpnRouting
import de.jamdevlab.noduslux.core.WifiNet
import de.jamdevlab.noduslux.core.frequencyOfChannel
import de.jamdevlab.noduslux.core.BleDevice
import de.jamdevlab.noduslux.core.BleFilter
import de.jamdevlab.noduslux.core.BleSort
import de.jamdevlab.noduslux.net.GattCharInfo
import de.jamdevlab.noduslux.net.GattServiceInfo
import de.jamdevlab.noduslux.net.GattValue
import de.jamdevlab.noduslux.ui.GattController
import de.jamdevlab.noduslux.ui.GattScreen
import de.jamdevlab.noduslux.ui.GattState
import de.jamdevlab.noduslux.ui.gattKey
import de.jamdevlab.noduslux.net.BleScanner
import de.jamdevlab.noduslux.net.CellReader
import de.jamdevlab.noduslux.net.CellReading
import de.jamdevlab.noduslux.net.VpnReader
import de.jamdevlab.noduslux.net.VpnStatus
import de.jamdevlab.noduslux.net.WifiScanner
import de.jamdevlab.noduslux.net.BeaconAdvertiser
import de.jamdevlab.noduslux.core.RssiSample
import de.jamdevlab.noduslux.core.SoundProtocol
import de.jamdevlab.noduslux.core.SuspectReason
import de.jamdevlab.noduslux.core.TrackerInfo
import de.jamdevlab.noduslux.core.TrackerKind
import de.jamdevlab.noduslux.core.TrackerState
import de.jamdevlab.noduslux.ui.SoundState
import de.jamdevlab.noduslux.ui.TrackerController
import de.jamdevlab.noduslux.ui.TrackerRow
import de.jamdevlab.noduslux.ui.TrackerScreen
import de.jamdevlab.noduslux.ui.BeaconController
import de.jamdevlab.noduslux.ui.BeaconKindOption
import de.jamdevlab.noduslux.ui.BeaconScreen
import de.jamdevlab.noduslux.ui.BleController
import de.jamdevlab.noduslux.ui.BleScreen
import de.jamdevlab.noduslux.ui.DeviceScreen
import de.jamdevlab.noduslux.ui.CellController
import de.jamdevlab.noduslux.ui.CellScreen
import de.jamdevlab.noduslux.ui.VpnController
import de.jamdevlab.noduslux.ui.VpnScreen
import de.jamdevlab.noduslux.ui.WifiController
import de.jamdevlab.noduslux.ui.WifiScreen
import de.jamdevlab.noduslux.net.NetworkSnapshot
import de.jamdevlab.noduslux.net.Transport
import de.jamdevlab.noduslux.ui.EditTilesScreen
import de.jamdevlab.noduslux.ui.HomeScreen
import de.jamdevlab.noduslux.ui.PingController
import de.jamdevlab.noduslux.ui.PingScreen
import de.jamdevlab.noduslux.ui.ScanController
import de.jamdevlab.noduslux.ui.ScanScreen
import de.jamdevlab.noduslux.data.ProfileStore
import de.jamdevlab.noduslux.ui.theme.NodusLuxTheme
import de.jamdevlab.noduslux.ui.theme.ThemeMode
import kotlinx.coroutines.MainScope
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.compose.foundation.layout.padding
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the main screens to build/screens/ for design review (no device needed).
 * Run with: ./gradlew --offline recordRoborazziDebug -Pscreenshots --tests '*ScreensTest*'
 * Sample data only: documentation IP ranges, no real networks.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Galaxy S24 at default display size: about 384 x 832 dp.
@Config(sdk = [35], qualifiers = "de-w384dp-h832dp-mdpi")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val net = NetworkSnapshot(
        transport = Transport.WIFI, ssid = "Home", rssi = -54, frequencyMhz = 5180, linkSpeedMbps = 866,
        ipv4 = "192.168.1.34", subnet = Subnet(Ipv4.parse("192.168.1.34")!!, 24), gateway = "192.168.1.1",
        dns = listOf("192.168.1.1"),
    )

    /** [screen] captures every window, needed for bottom sheets (they are separate windows). */
    private fun shot(name: String, mode: ThemeMode = ThemeMode.LIGHT, after: () -> Unit = {}, screen: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { NodusLuxTheme(mode = mode) { content() } }
        compose.waitForIdle()
        // Sample data is set after the first frame, because the screens load real (empty) data on start.
        after()
        compose.waitForIdle()
        val path = if (name.startsWith("docs/")) "../$name.png" else "build/screens/$name.png"
        if (screen) captureScreenRoboImage(path) else compose.onRoot().captureRoboImage(path)
    }

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun grant(vararg p: String) = org.robolectric.Shadows.shadowOf(app).grantPermissions(*p)

    private fun wifiController(): WifiController {
        grant(android.Manifest.permission.ACCESS_FINE_LOCATION)
        return WifiController(MainScope(), WifiScanner(app))
    }

    private fun n(ssid: String?, b: String, rssi: Int, ch: Int, w: Int = 20, sec: Security = Security.WPA2, band: Band = Band.GHZ_2_4): WifiNet {
        val f = frequencyOfChannel(ch, band)
        // Wide channels are centred on the middle of their 20 MHz blocks; 40 MHz above, 80 MHz centre given by the caller's channel.
        val center = when (w) { 40 -> f + 10; 80 -> f + 30; 160 -> f + 70; else -> f }
        return WifiNet(ssid, b, rssi, f, center, w, sec)
    }

    private val sampleNets = listOf(
        n("Home", "own", -48, 6), n("Office", "a", -61, 1), n("Guest", "b", -67, 6, 40),
        n(null, "c", -72, 11), n("Gast", "d", -80, 11, sec = Security.OPEN), n("o2-WLAN42", "e", -84, 3),
        n("Home 5G", "own5", -52, 36, 80, band = Band.GHZ_5), n("Office", "a5", -60, 52, 80, band = Band.GHZ_5),
        n("Neighbor-5G", "b5", -71, 100, 40, band = Band.GHZ_5), n("Café", "c5", -77, 149, band = Band.GHZ_5),
        n("Home 6G", "own6", -55, 37, 160, Security.WPA3, Band.GHZ_6), n("Router6", "a6", -66, 5, 80, Security.WPA3, Band.GHZ_6),
        n("Mesh-6E", "b6", -73, 101, 40, Security.WPA3, Band.GHZ_6),
    )

    private fun wifiShot(name: String, band: Band?, analyzer: Boolean, mode: ThemeMode = ThemeMode.LIGHT) {
        val c = wifiController()
        shot(name, mode, after = {
            c.stop()
            c.ownBssid = when (band) { Band.GHZ_5 -> "own5"; Band.GHZ_6 -> "own6"; else -> "own" }
            c.band = if (analyzer) null else band
            c.chartBand = band
            c.analyzer = analyzer
            c.supportedBands = Band.entries.toSet()
            c.updated = 0
            c.nets = sampleNets
        }) { WifiScreen(c, {}) }
    }

    @Test fun wifi() = wifiShot("wifi", Band.GHZ_2_4, analyzer = false)
    @Test fun wifiChannels24() = wifiShot("wifi-channels-2.4", Band.GHZ_2_4, analyzer = true)
    @Test fun wifiChannels5() = wifiShot("wifi-channels-5", Band.GHZ_5, analyzer = true)
    @Test fun wifiChannels6Dark() = wifiShot("wifi-channels-6-dark", Band.GHZ_6, analyzer = true, mode = ThemeMode.DARK)

    private fun bleController(): BleController {
        grant(android.Manifest.permission.BLUETOOTH_SCAN)
        val c = BleController(MainScope(), BleScanner(app))
        val now = System.currentTimeMillis()
        // Advertisement of the thermometer: flags, appearance 0x0300 (thermometer), service 0x181A, local name.
        val raw = byteArrayOf(2, 0x01, 0x06, 3, 0x19, 0x00, 0x03, 3, 0x03, 0x1A, 0x18, 12, 0x09) + "Thermometer".toByteArray()
        fun uuid(short: String) = "0000$short-0000-1000-8000-00805f9b34fb"
        c.devices = listOf(
            BleDevice("4C:11:22:33:44:01", "Headphones", -52, "Samsung", null, true, now, companyId = 0x0075, serviceUuids = listOf(uuid("180f")), appearance = 0x0940, intervalMs = 102),
            BleDevice("6A:11:22:33:44:02", null, -64, "Apple", null, false, now, de.jamdevlab.noduslux.core.BeaconKind.IBEACON, companyId = 0x004C, intervalMs = 98),
            BleDevice("D4:11:22:33:44:03", "Thermometer", -71, "Xiaomi", -8, true, now, companyId = 0x038F, serviceUuids = listOf(uuid("181a"), uuid("180f"), "6e400001-b5a3-f393-e0a9-e50e24dcca9e"), appearance = 0x0300, raw = raw, intervalMs = 1000),
            BleDevice("F0:11:22:33:44:04", null, -88, null, null, false, now - 20_000, intervalMs = 250),
            BleDevice("24:11:22:33:44:05", "Fitness band", -77, "Huami", null, true, now - 3_000, companyId = 0x0157, intervalMs = 400),
            BleDevice("38:11:22:33:44:06", null, -58, "Microsoft", null, true, now, companyId = 0x0006, intervalMs = 150),
        ).associateBy { it.address }
        c.order = c.devices.values.sortedByDescending { it.rssi }.map { it.address }
        c.selected = "D4:11:22:33:44:03"
        c.history = mapOf("D4:11:22:33:44:03" to List(40) { -71 + ((it * 7) % 9) - 4 })
        // Two minutes of signal that dips into "poor" and then rises again (warmer).
        for (i in 0 until 120) c.rssiHistory.add("D4:11:22:33:44:03", now - (120 - i) * 1_000L, -70 - (if (i < 70) i / 5 else (120 - i) / 4) + ((i * 7) % 5) - 2)
        return c
    }

    @Test fun bleChart() {
        val c = bleController()
        shot("ble-chart", after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    private fun trackerController(): TrackerController {
        grant(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.ACCESS_FINE_LOCATION)
        val c = TrackerController(MainScope(), BleScanner(app), app)
        val now = System.currentTimeMillis()
        val samples = List(120) { RssiSample(now - (120 - it) * 1_000L, -62 - (it % 17) / 2 + (if (it > 80) 8 else 0)) }
        c.rows = listOf(
            TrackerRow("AA:01", TrackerInfo(TrackerKind.AIRTAG, TrackerState.SEPARATED, SoundProtocol.AIRTAG), now - 14 * 60_000L, now, 412, -63,
                setOf(SuspectReason.LONG_TIME, SuspectReason.MOVED), samples),
            TrackerRow("AA:02", TrackerInfo(TrackerKind.TILE, TrackerState.UNKNOWN, null), now - 3 * 60_000L, now, 90, -78, emptySet(), samples),
            TrackerRow("AA:03", TrackerInfo(TrackerKind.SAMSUNG, TrackerState.NEAR_OWNER, null), now - 60_000L, now, 31, -85, emptySet(), emptyList()),
        )
        c.locationUsed = true
        return c
    }

    @Test fun trackerSearch() {
        val c = trackerController()
        shot("tracker", after = { c.stop(); c.error = null }) { TrackerScreen(c, {}, {}) }
    }

    @Test fun trackerSuspectSound() {
        val c = trackerController().apply { selected = "AA:01"; sound = "AA:01" to SoundState.SENT }
        shot("tracker-suspect-dark", ThemeMode.DARK, after = { c.error = null; c.sound = "AA:01" to SoundState.SENT }) { TrackerScreen(c, {}, {}) }
    }

    @Test fun trackerNoSound() {
        val c = trackerController().apply { selected = "AA:02" }
        shot("tracker-tile", after = { c.error = null }) { TrackerScreen(c, {}, {}) }
    }

    @Test fun beacon() {
        grant(android.Manifest.permission.BLUETOOTH_ADVERTISE)
        val c = BeaconController(MainScope(), BeaconAdvertiser(app))
        shot("beacon", ThemeMode.DARK) { BeaconScreen(c) {} }
    }

    @Test fun beaconUrlError() {
        grant(android.Manifest.permission.BLUETOOTH_ADVERTISE)
        val c = BeaconController(MainScope(), BeaconAdvertiser(app)).apply { kind = BeaconKindOption.EDDYSTONE_URL }
        shot("beacon-url-error", after = { c.url = "https://a-very-long-example-host.org/path"; c.start() }) { BeaconScreen(c) {} }
    }

    @Test fun ble() {
        val c = bleController()
        shot("ble", after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    @Test fun bleDark() {
        val c = bleController().apply { detailsShown = true }
        shot("ble-dark", ThemeMode.DARK, after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    @Test fun bleList() {
        val c = bleController().apply { selected = null }
        shot("ble-list", ThemeMode.DARK, after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    @Test fun bleRadarSelected() {
        val c = bleController().apply { selected = "4C:11:22:33:44:01"; finding = false }
        shot("ble-radar-selected", ThemeMode.DARK, after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    // English dark shots for docs/ and the social preview (name "docs/..." is written relative to the repo root).
    @Config(qualifiers = "en-w384dp-h832dp-mdpi")
    @Test fun docHome() = shot("docs/screenshots/en/1", ThemeMode.DARK) { HomeScreen(net, DeviceSummary(14, 1, 3, System.currentTimeMillis() - 180_000), TileConfig.DEFAULT, {}, {}) }

    @Config(qualifiers = "en-w384dp-h832dp-mdpi")
    @Test fun docWifi() {
        val c = wifiController()
        shot("docs/screenshots/en/2", ThemeMode.DARK, after = {
            c.stop(); c.ownBssid = "own5"; c.band = null; c.chartBand = Band.GHZ_5; c.analyzer = true
            c.supportedBands = Band.entries.toSet(); c.updated = 0; c.nets = sampleNets
        }) { WifiScreen(c, {}) }
    }

    @Config(qualifiers = "en-w384dp-h832dp-mdpi")
    @Test fun docBle() {
        val c = bleController().apply { selected = "4C:11:22:33:44:01"; finding = false }
        shot("docs/screenshots/en/3", ThemeMode.DARK, after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    @Config(qualifiers = "en-w384dp-h832dp-mdpi")
    @Test fun docScan() {
        val now = System.currentTimeMillis()
        val c = ScanController(MainScope(), ProfileStore(app)).apply { load(net); devices = fakeLan(now); lastScan = now - 60_000 }
        shot("docs/screenshots/en/4", ThemeMode.DARK) { ScanScreen(c, net, {}, {}) }
    }

    @Config(qualifiers = "en-w384dp-h832dp-mdpi")
    @Test fun docTracker() {
        val c = trackerController()
        shot("docs/screenshots/en/5", ThemeMode.DARK, after = { c.stop(); c.error = null }) { TrackerScreen(c, {}, {}) }
    }

    @Test fun bleFiltered() {
        val c = bleController().apply { filter = BleFilter(named = true, connectable = true); sort = BleSort.NAME }
        shot("ble-filtered", after = { c.stop(); c.error = null }, screen = true) { BleScreen(c, {}, {}) }
    }

    private fun gattController(): GattController {
        grant(android.Manifest.permission.BLUETOOTH_CONNECT)
        fun uuid(short: String) = "0000$short-0000-1000-8000-00805f9b34fb"
        val nus = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
        return GattController(MainScope(), app).apply {
            name = "Thermometer"; target = "D4:11:22:33:44:03"
            state = GattState.CONNECTED; mtu = 247
            services = listOf(
                GattServiceInfo(uuid("1800"), listOf(GattCharInfo(uuid("2a00"), 0x02, emptyList()), GattCharInfo(uuid("2a01"), 0x02, emptyList()))),
                GattServiceInfo(uuid("180f"), listOf(GattCharInfo(uuid("2a19"), 0x12, listOf(uuid("2902"))))),
                GattServiceInfo(uuid("181a"), listOf(GattCharInfo(uuid("2a6e"), 0x12, listOf(uuid("2902"))))),
                GattServiceInfo(nus, listOf(
                    GattCharInfo("6e400002-b5a3-f393-e0a9-e50e24dcca9e", 0x0C, emptyList()),
                    GattCharInfo("6e400003-b5a3-f393-e0a9-e50e24dcca9e", 0x10, listOf(uuid("2902"))),
                )),
            )
            values = mapOf(
                gattKey(uuid("1800"), uuid("2a00")) to GattValue("Thermometer".toByteArray()),
                gattKey(uuid("180f"), uuid("2a19")) to GattValue(byteArrayOf(87)),
                gattKey(uuid("181a"), uuid("2a6e")) to GattValue(byteArrayOf(0x66, 0x08), 14),
            )
            subscribed = setOf(gattKey(uuid("181a"), uuid("2a6e")))
            expanded = gattKey(nus, "6e400002-b5a3-f393-e0a9-e50e24dcca9e")
            writeInput = "48 65 6C 6C 6F"
        }
    }

    @Test fun gatt() { val c = gattController(); shot("gatt") { GattScreen(c) {} } }
    @Test fun gattWrite() {
        val c = gattController()
        c.services = c.services.takeLast(1)
        shot("gatt-write") { GattScreen(c) {} }
    }
    @Test fun gattDark() { val c = gattController(); shot("gatt-dark", ThemeMode.DARK) { GattScreen(c) {} } }
    @Test fun gattConnecting() {
        grant(android.Manifest.permission.BLUETOOTH_CONNECT)
        val c = GattController(MainScope(), app).apply { name = "Thermometer"; target = "D4:11:22:33:44:03"; state = GattState.FAILED; error = "gatt_connect" }
        shot("gatt-failed") { GattScreen(c) {} }
    }

    @Test fun cell() {
        grant(android.Manifest.permission.ACCESS_FINE_LOCATION)
        val c = CellController(CellReader(app))
        shot("cell", after = {
            c.readings = listOf(
                CellReading("LTE", true, "Netz A", -95, -11, 8, listOf(3), 1300, 210, 12345, 26843545),
                CellReading("5G NR", false, null, -104, -13, 2, listOf(78), 636666, 41, null, null),
                CellReading("LTE", false, null, -109, null, null, listOf(20), 6300, 87, null, null),
            )
            c.updated = 0
        }) { CellScreen(c, "Netz A", {}) }
    }

    @Test fun vpn() {
        val c = VpnController(MainScope(), VpnReader(app))
        shot("vpn", after = {
            c.status = VpnStatus(
                active = true, interfaceName = "tun0", addresses = listOf("10.8.0.2/24"), dns = listOf("10.8.0.1"),
                routes = listOf("0.0.0.0/0", "10.8.0.0/24"), routing = VpnRouting(Tunnel.FULL, Tunnel.NONE), ipv6Leak = true, leakedIpv6 = "2001:db8::5", underlying = "WIFI",
            )
        }) { VpnScreen(c, "Home", {}) }
    }

    @Test fun homeLight() = shot("home-light") { HomeScreen(net, DeviceSummary(14, 1, 3, System.currentTimeMillis() - 180_000), TileConfig.DEFAULT, {}, {}) }
    @Test fun homeLargeFont() = shot("home-font-130") {
        val d = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f)) {
            HomeScreen(net, DeviceSummary(14, 1, 3, System.currentTimeMillis() - 180_000), TileConfig.DEFAULT, {}, {})
        }
    }
    @Test fun tools() = shot("tools") { de.jamdevlab.noduslux.ui.AllToolsScreen({}, null) }
    @Test fun homeDark() = shot("home-dark", ThemeMode.DARK) { HomeScreen(net, DeviceSummary(14, 1, 3, System.currentTimeMillis() - 180_000), TileConfig.DEFAULT, {}, {}) }
    @Test fun homeKnownHidden() = shot("home-known-hidden") { HomeScreen(net, DeviceSummary(14, 1, 3, System.currentTimeMillis() - 180_000), TileConfig.DEFAULT, {}, {}, showKnown = false) }
    @Test fun editTiles() = shot("edit-tiles") { EditTilesScreen(TileConfig.decode("scan,ping,-wol"), {}, {}) }

    @Test fun ping() {
        val c = PingController(MainScope()).apply {
            host = "192.168.1.1"
            resolved = "192.168.1.1"
            stats = PingStats(listOf(3.1, 2.8, 4.0, 2.9, 15.2, 3.3, 3.0).mapIndexed { i, t -> PingReply(i + 1, 64, t) }, sent = 8)
        }
        shot("ping") { PingScreen(c, {}) }
    }

    private fun fakeLan(now: Long) = listOf(
        DeviceView(KnownDevice("192.168.1.1", "router.lan", 0, now, listOf(53, 80, 443), kind = "router"), online = true, isNew = false, latencyMs = 2),
        DeviceView(KnownDevice("192.168.1.20", "nas", 0, now, listOf(22, 445, 5001), mac = "02:00:00:aa:bb:01", kind = "nas"), online = true, isNew = false, latencyMs = 3),
        DeviceView(KnownDevice("192.168.1.22", "Living room TV", 0, now, listOf(8009), kind = "tv"), online = true, isNew = false, latencyMs = 6),
        DeviceView(KnownDevice("192.168.1.25", "Printer", 0, now, listOf(80, 631, 9100), kind = "printer"), online = true, isNew = false, latencyMs = 9),
        DeviceView(KnownDevice("192.168.1.31", "desktop", 0, now, listOf(445, 139), mac = "02:00:00:11:22:33", kind = "computer"), online = true, isNew = false, latencyMs = 4),
        DeviceView(KnownDevice("192.168.1.34", null, 0, now, kind = "unknown"), online = true, isNew = false, latencyMs = 1),
        DeviceView(KnownDevice("192.168.1.38", "Light bridge", 0, now, listOf(80, 443), kind = "iot"), online = true, isNew = false, latencyMs = 5),
        DeviceView(KnownDevice("192.168.1.44", "Kitchen speaker", 0, now, kind = "speaker", userName = "Kitchen", note = "Next to the window"), online = true, isNew = false, latencyMs = 12),
        DeviceView(KnownDevice("192.168.1.57", "Phone", 0, now, listOf(62078), kind = "phone"), online = true, isNew = true, latencyMs = 11),
        DeviceView(KnownDevice("192.168.1.60", "Front door camera", 0, now, listOf(554), kind = "camera"), online = true, isNew = false, latencyMs = 15),
        DeviceView(KnownDevice("192.168.1.71", "Console", 0, now, kind = "console"), online = true, isNew = false, latencyMs = 8),
        DeviceView(KnownDevice("192.168.1.40", "VR headset", 0, now - 7_200_000, kind = "vr"), online = false, isNew = false),
    )

    @Test fun scan() {
        val now = System.currentTimeMillis()
        val c = ScanController(MainScope(), ProfileStore(app)).apply {
            load(net)
            devices = fakeLan(now)
            lastScan = now - 60_000
        }
        shot("scan") { ScanScreen(c, net, {}, {}) }
    }

    @Test fun scanDark() {
        val now = System.currentTimeMillis()
        val c = ScanController(MainScope(), ProfileStore(app)).apply {
            load(net)
            devices = fakeLan(now)
            lastScan = now - 60_000
        }
        shot("scan-dark", ThemeMode.DARK) { ScanScreen(c, net, {}, {}) }
    }

    @Test fun device() {
        val now = System.currentTimeMillis()
        val ip = "192.168.1.25"
        val c = ScanController(MainScope(), ProfileStore(app)).apply {
            devices = listOf(DeviceView(KnownDevice(ip, "Printer", now - 86_400_000L * 30, now, listOf(80, 631, 9100), mac = "02:00:00:aa:bb:cc", kind = "printer"), online = true, isNew = false, latencyMs = 9))
            info = mapOf(ip to HostInfo(
                mdns = listOf(MdnsService("Laser printer", "_ipp._tcp", ip, 631, mapOf("ty" to "Laser printer", "adminurl" to "http://$ip/"))),
                upnp = UpnpInfo("Laser printer", "Printer Co", "LP-100", "urn:schemas-upnp-org:device:Printer:1", "http://$ip/"),
            ))
        }
        shot("device") { DeviceScreen(ip, c, net, {}, {}) }
    }

    private fun printerController(ip: String, now: Long) = ScanController(MainScope(), ProfileStore(app)).apply {
        devices = listOf(DeviceView(KnownDevice(ip, "Printer", now - 86_400_000L * 30, now, listOf(22, 80, 443, 631, 9100), mac = "02:00:00:aa:bb:cc", kind = "printer",
            note = "Hallway upstairs. Spare toner in the cupboard."), online = true, isNew = false, latencyMs = 9))
    }

    @Test fun deviceEdit() {
        val ip = "192.168.1.25"
        val c = printerController(ip, System.currentTimeMillis())
        compose.setContent { NodusLuxTheme(mode = ThemeMode.LIGHT) { DeviceScreen(ip, c, net, {}, {}) } }
        compose.waitForIdle()
        // Manual clock: the dialog's focus and cursor animations never let Compose go idle.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Bearbeiten").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNode(isDialog()).captureRoboImage("build/screens/device-edit.png")
    }

    @Config(qualifiers = "de-w384dp-h1800dp-mdpi")
    @Test fun deviceDetails() {
        val ip = "192.168.1.25"
        val c = printerController(ip, System.currentTimeMillis()).apply {
            fun l(src: String, f: de.jamdevlab.noduslux.core.ProbeField, v: String) = de.jamdevlab.noduslux.core.ProbeLine(src, f, v)
            details = mapOf(ip to listOf(
                l("HTTPS :443", ProbeField.SERVER, "debut/1.30"), l("HTTPS :443", ProbeField.TITLE, "Laser printer"),
            ) + de.jamdevlab.noduslux.core.DeviceProbes.tlsLines("TLS :443", "CN=BRN008077AABBCC", "CN=BRN008077AABBCC", 1_798_761_600_000L) + listOf(
                l("SSH :22", ProbeField.BANNER, "SSH-2.0-dropbear_2022.83"),
                l("IPP", ProbeField.MODEL, "Laser printer"), l("IPP", ProbeField.STATE, "idle"), l("IPP", ProbeField.SUPPLY, "Black Toner: 80 %"),
            ))
        }
        shot("device-details") { DeviceScreen(ip, c, net, {}, {}) }
    }

    @Test fun trace() {
        val c = de.jamdevlab.noduslux.ui.TraceController(MainScope()).apply {
            host = "one.one.one.one"
            hops = listOf(
                de.jamdevlab.noduslux.core.TraceHop(1, "192.168.1.1", 1.8, "router.lan"),
                de.jamdevlab.noduslux.core.TraceHop(2, "100.64.0.1", 9.4),
                de.jamdevlab.noduslux.core.TraceHop(3, null, null),
                de.jamdevlab.noduslux.core.TraceHop(4, "1.1.1.1", 12.0, "one.one.one.one"),
            )
            reached = true
        }
        shot("trace") { de.jamdevlab.noduslux.ui.TraceScreen(c) {} }
    }

    @Test fun tls() {
        val c = de.jamdevlab.noduslux.ui.TlsController(MainScope()).apply {
            target = "example.com"
            info = de.jamdevlab.noduslux.core.TlsInfo(
                "TLSv1.3", "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384", "example.com", "Let's Encrypt R11",
                System.currentTimeMillis() - 60 * 86_400_000L, System.currentTimeMillis() + 20 * 86_400_000L,
                listOf("example.com", "www.example.com", "*.example.org"), 3,
            )
        }
        shot("tls") { de.jamdevlab.noduslux.ui.TlsScreen(c) {} }
    }

    @Config(qualifiers = "de-w384dp-h1500dp-mdpi")
    @Test fun http() {
        val c = de.jamdevlab.noduslux.ui.HttpController(MainScope()).apply {
            onUrl("http://example.com/")
            result = de.jamdevlab.noduslux.core.HttpResult(
                301, "Moved Permanently", 84,
                listOf("Location" to "https://www.example.com/some/very/long/path?with=query&and=more&parameters=to-test-wrapping", "Content-Type" to "text/html", "Server" to "nginx"),
                "<html>\n<head><title>301 Moved Permanently</title></head>\n<body>\n<center><h1>301 Moved Permanently</h1></center>\n</body>\n</html>",
                sizeBytes = 134, totalMs = 91,
            )
        }
        shot("http") { de.jamdevlab.noduslux.ui.HttpScreen(c) {} }
    }

    @Config(qualifiers = "de-w384dp-h1900dp-mdpi")
    @Test fun httpRequest() {
        val c = de.jamdevlab.noduslux.ui.HttpController(MainScope()).apply {
            method = "POST"
            onUrl("https://api.example.com/v1/items?limit=10")
            onParams(params + de.jamdevlab.noduslux.core.KeyValueRow("sort", "name asc") + de.jamdevlab.noduslux.core.KeyValueRow("debug", "1", enabled = false))
            headers = listOf(de.jamdevlab.noduslux.core.KeyValueRow("Accept", "application/json"), de.jamdevlab.noduslux.core.KeyValueRow("X-Trace", "off", enabled = false))
            bodyType = de.jamdevlab.noduslux.core.HttpBodyType.JSON
            body = "{\"name\": \"Lamp\", \"on\": true}"
            auth = de.jamdevlab.noduslux.core.HttpAuthType.BEARER; token = "secret-token"
            open = de.jamdevlab.noduslux.ui.HttpSection.entries.toSet()
        }
        shot("http-request") { de.jamdevlab.noduslux.ui.HttpScreen(c) {} }
    }

    @Config(qualifiers = "de-w384dp-h1500dp-mdpi")
    @Test fun httpResponse() {
        val c = de.jamdevlab.noduslux.ui.HttpController(MainScope()).apply {
            onUrl("https://api.example.com/v1/items/42")
            headersOpen = true
            result = de.jamdevlab.noduslux.core.HttpResult(
                200, "OK", 61,
                listOf("Content-Type" to "application/json; charset=utf-8", "Cache-Control" to "no-store", "Server" to "example"),
                "{\"id\":42,\"name\":\"Lamp\",\"tags\":[\"light\",\"living room\"],\"state\":{\"on\":true,\"level\":0.8},\"empty\":{}}",
                sizeBytes = 98, totalMs = 74,
            )
        }
        shot("http-response") { de.jamdevlab.noduslux.ui.HttpScreen(c) {} }
    }

    @Test fun mdns() {
        val c = de.jamdevlab.noduslux.ui.MdnsController(MainScope(), de.jamdevlab.noduslux.net.MdnsBrowser(app)).apply {
            services = listOf(
                de.jamdevlab.noduslux.core.MdnsService("Living room TV", "_googlecast._tcp", "192.168.1.40", 8009),
                de.jamdevlab.noduslux.core.MdnsService("Laser printer with a very long name", "_ipp._tcp", "192.168.1.52", 631),
                de.jamdevlab.noduslux.core.MdnsService("Laser printer", "_printer._tcp", null, 0),
            )
        }
        shot("mdns") { de.jamdevlab.noduslux.ui.MdnsScreen(c) {} }
    }

    @Test fun tcp() {
        val c = de.jamdevlab.noduslux.ui.TcpController(MainScope()).apply {
            host = "192.168.1.1"; payload = "GET / HTTP/1.0\n"
            response = "HTTP/1.0 200 OK··\nServer: test\n" to 12L
        }
        shot("tcp") { de.jamdevlab.noduslux.ui.TcpScreen(c) {} }
    }

    @Test fun mqtt() {
        val c = de.jamdevlab.noduslux.ui.MqttController(MainScope()).apply {
            host = "192.0.2.10"; user = "demo"; pubTopic = "test/ping"
        }
        shot("mqtt", after = {
            c.connected = true; c.count = 2
            c.messages = listOf(
                    de.jamdevlab.noduslux.ui.MqttMessage("home/livingroom/temperature", "21.5", false, true, 1_700_000_000_000),
                    de.jamdevlab.noduslux.ui.MqttMessage("home/door", "00 FF 10 7A", true, false, 1_700_000_005_000),
            )
        }) { de.jamdevlab.noduslux.ui.MqttScreen(c) {} }
    }

    @Config(qualifiers = "de-w384dp-h1500dp-mdpi")
    @Test fun mqttTree() {
        val c = de.jamdevlab.noduslux.ui.MqttController(MainScope()).apply { host = "192.0.2.10"; pubTopic = "test/ping" }
        shot("mqtt-tree", after = {
            c.connected = true
            val t = 1_700_000_000_000
            c.receive("home/livingroom/temperature", "20.9", false, false, t)
            c.receive("home/livingroom/temperature", "21.5", false, true, t + 60_000)
            c.receive("home/livingroom/humidity", "48", false, false, t + 61_000)
            c.receive("home/kitchen/light", "{\"on\":true}", false, false, t + 62_000)
            c.receive("home/door", "00 FF 10 7A", true, false, t + 63_000)
            c.receive("zigbee2mqtt/bridge/state", "online", false, true, t + 64_000)
            c.treeView = true
            c.expanded = setOf("home", "home/livingroom")
            c.selected = "home/livingroom/temperature"
        }) { de.jamdevlab.noduslux.ui.MqttScreen(c) {} }
    }

    @Test fun snmp() {
        val c = de.jamdevlab.noduslux.ui.SnmpController(MainScope()).apply { host = "192.0.2.1" }
        shot("snmp", after = {
            c.rows = listOf(
                    de.jamdevlab.noduslux.core.VarBind("1.3.6.1.2.1.1.1.0", de.jamdevlab.noduslux.core.SnmpValue.Str("Linux router 5.15.0 #1 SMP aarch64".toByteArray())),
                    de.jamdevlab.noduslux.core.VarBind("1.3.6.1.2.1.1.3.0", de.jamdevlab.noduslux.core.SnmpValue.TimeTicks(8_646_100)),
                    de.jamdevlab.noduslux.core.VarBind("1.3.6.1.2.1.1.5.0", de.jamdevlab.noduslux.core.SnmpValue.Str("router".toByteArray())),
                    de.jamdevlab.noduslux.core.VarBind("1.3.6.1.2.1.2.2.1.8.1", de.jamdevlab.noduslux.core.SnmpValue.Int32(1)),
            )
        }) { de.jamdevlab.noduslux.ui.SnmpScreen(c) {} }
    }

    private fun fritz() = de.jamdevlab.noduslux.ui.FritzController(MainScope(), ProfileStore(app)).apply { host = "192.168.1.1"; user = "noduslux"; password = "secret" }

    @Config(qualifiers = "de-w384dp-h1500dp-mdpi")
    @Test fun fritzLines() {
        val c = fritz()
        shot("fritz-lines", after = {
            val F = de.jamdevlab.noduslux.core.Fritz
            c.results = mapOf(
                de.jamdevlab.noduslux.ui.FritzSection.DSL to de.jamdevlab.noduslux.ui.FritzResult.Blocks(listOf(F.dsl(
                    mapOf("NewStatus" to "Up", "NewDownstreamCurrRate" to "108544", "NewUpstreamCurrRate" to "40000", "NewDownstreamMaxRate" to "118000", "NewUpstreamMaxRate" to "46000",
                        "NewDownstreamNoiseMargin" to "63", "NewUpstreamNoiseMargin" to "71", "NewDownstreamAttenuation" to "135", "NewUpstreamAttenuation" to "92"),
                    mapOf("NewCRCErrors" to "12", "NewATUCCRCErrors" to "3", "NewFECErrors" to "480", "NewATUCFECErrors" to "95", "NewErroredSecs" to "7", "NewSeverelyErroredSecs" to "0")))),
                de.jamdevlab.noduslux.ui.FritzSection.WAN to de.jamdevlab.noduslux.ui.FritzResult.Blocks(listOf(F.wan(
                    mapOf("NewWANAccessType" to "DSL", "NewPhysicalLinkStatus" to "Up", "NewLayer1DownstreamMaxBitRate" to "108544000", "NewLayer1UpstreamMaxBitRate" to "40000000"),
                    mapOf("NewTotalBytesSent" to "1572864000"), mapOf("NewTotalBytesReceived" to "9876543210"),
                    mapOf("NewExternalIPAddress" to "203.0.113.7"), mapOf("NewConnectionStatus" to "Connected", "NewUptime" to "189300")))),
                de.jamdevlab.noduslux.ui.FritzSection.WLAN to de.jamdevlab.noduslux.ui.FritzResult.Blocks(listOf(
                    F.wlan(1, mapOf("NewSSID" to "Home", "NewStatus" to "Up", "NewChannel" to "6", "NewStandard" to "n"), mapOf("NewTotalAssociations" to "9")),
                    F.wlan(3, mapOf("NewSSID" to "Gast", "NewStatus" to "Disabled", "NewChannel" to "6", "NewStandard" to "n"), null))),
            )
        }) { de.jamdevlab.noduslux.ui.FritzScreen(c, NetworkSnapshot(gateway = "192.168.1.1")) {} }
    }

    @Config(qualifiers = "de-w384dp-h1500dp-mdpi")
    @Test fun fritzHostsCalls() {
        val c = fritz()
        shot("fritz-hosts-calls", after = {
            val S = de.jamdevlab.noduslux.ui.FritzSection.entries.associateBy { it.name }
            c.results = mapOf(
                S.getValue("DSL") to de.jamdevlab.noduslux.ui.FritzResult.Failed("router_missing_service"),
                S.getValue("HOSTS") to de.jamdevlab.noduslux.ui.FritzResult.Hosts(listOf(
                    de.jamdevlab.noduslux.core.FritzHost("nas", "192.168.1.20", "AA:BB:CC:00:11:22", true, "Ethernet"),
                    de.jamdevlab.noduslux.core.FritzHost("pixel", "192.168.1.31", "AA:BB:CC:00:11:33", true, "802.11"),
                    de.jamdevlab.noduslux.core.FritzHost("printer", "192.168.1.44", "AA:BB:CC:00:11:44", false, "Ethernet"))),
                S.getValue("CALLS") to de.jamdevlab.noduslux.ui.FritzResult.Calls(listOf(
                    de.jamdevlab.noduslux.core.FritzCall(de.jamdevlab.noduslux.core.CallType.IN, "0123 456789", "Contact", "03.12.26 18:30", "0:05"),
                    de.jamdevlab.noduslux.core.FritzCall(de.jamdevlab.noduslux.core.CallType.OUT, "040 9876543", null, "03.12.26 18:00", "0:12"),
                    de.jamdevlab.noduslux.core.FritzCall(de.jamdevlab.noduslux.core.CallType.MISSED, "", null, "02.12.26 09:00", "0:00"))),
            )
            c.applied = 2
        }) { de.jamdevlab.noduslux.ui.FritzScreen(c, NetworkSnapshot(gateway = "192.168.1.1")) {} }
    }

    @Test fun igd() {
        val c = de.jamdevlab.noduslux.ui.IgdController(MainScope(), de.jamdevlab.noduslux.net.SsdpSearch(app))
        shot("igd", after = {
            c.info = de.jamdevlab.noduslux.core.IgdInfo(
                "http://192.168.1.1:49000/igddesc.xml", "Router", "Vendor", "Router", "WANIPConnection:1", "203.0.113.7", "Connected", 189_300, "ERROR_NONE",
                listOf(
                    de.jamdevlab.noduslux.core.PortMapping("TCP", "51413", "192.168.1.20", "51413", true, "Torrent", "", 0),
                    de.jamdevlab.noduslux.core.PortMapping("UDP", "3478", "192.168.1.31", "3478", false, "", "198.51.100.4", 3600),
                ), true,
            )
        }) { de.jamdevlab.noduslux.ui.IgdScreen(c, "192.168.1.1") {} }
    }

    @Test fun mtu() {
        val c = de.jamdevlab.noduslux.ui.MtuController(MainScope()).apply { host = "one.one.one.one"; mtu = 1492; probes = 3 }
        shot("mtu") { de.jamdevlab.noduslux.ui.MtuScreen(c) {} }
    }

    @Test fun ssdp() {
        val c = de.jamdevlab.noduslux.ui.SsdpController(MainScope(), de.jamdevlab.noduslux.net.SsdpSearch(app)).apply {
            devices = listOf(de.jamdevlab.noduslux.core.SsdpDevice("192.168.1.1", "Linux/5.4 UPnP/1.0 Router UPnP/1.0", listOf("upnp:rootdevice", "urn:schemas-upnp-org:device:InternetGatewayDevice:1")))
        }
        shot("ssdp") { de.jamdevlab.noduslux.ui.SsdpScreen(c) {} }
    }

    @Test fun module() {
        val c = de.jamdevlab.noduslux.ui.ModuleController(MainScope(), app).apply {
            info = de.jamdevlab.noduslux.core.ModuleInfo("NodusLux", "esp32", "0.1.0", 1, "24:6f:28:aa:bb:cc", listOf("scan", "survey", "ap"))
            survey = listOf(
                de.jamdevlab.noduslux.core.SurveyChannel(1, 412, 22, 0),
                de.jamdevlab.noduslux.core.SurveyChannel(6, 901, 64, 3),
                de.jamdevlab.noduslux.core.SurveyChannel(11, 1500, 81, 0),
            )
            apOn = true
            clients = listOf(de.jamdevlab.noduslux.core.ApClient("aa:bb:cc:dd:ee:01", "192.168.4.2", -41))
        }
        shot("module") { de.jamdevlab.noduslux.ui.ModuleScreen(c, null) }
    }

    @Test fun moduleConnect() {
        val c = de.jamdevlab.noduslux.ui.ModuleController(MainScope(), app).apply { error = "usb_none" }
        shot("module-connect") { de.jamdevlab.noduslux.ui.ModuleScreen(c, null) }
    }

    @Test fun moduleFlash() {
        val c = de.jamdevlab.noduslux.ui.ModuleController(MainScope(), app).apply {
            flashStep = de.jamdevlab.noduslux.net.EspFlasher.Step.WRITE
            flashProgress = 0.42f
        }
        shot("module-flash") { de.jamdevlab.noduslux.ui.ModuleScreen(c, null) }
    }

    private fun toolsModule(page: de.jamdevlab.noduslux.ui.ModulePage) = de.jamdevlab.noduslux.ui.ModuleController(MainScope(), app).apply {
        info = de.jamdevlab.noduslux.core.ModuleInfo("Werkstatt", "esp32", "0.3.0", 1, "24:6f:28:aa:bb:cc", listOf("scan", "survey", "ap", "join", "dhcp", "iperf", "wol", "pcap", "beacon", "ota", "name", "wlog", "blescan", "ping", "roam"))
        this.page = page
        kind = de.jamdevlab.noduslux.net.LinkKind.BLE
        extras.joined = de.jamdevlab.noduslux.core.ModuleJoin("Home", "192.168.1.57", "255.255.255.0", "192.168.1.1", "192.168.1.1", "aa:bb:cc:dd:ee:ff", 6, -52)
        extras.offers = listOf(
            de.jamdevlab.noduslux.core.DhcpOffer("192.168.1.1", "192.168.1.80", "255.255.255.0", "192.168.1.1", "192.168.1.1", 864000),
            de.jamdevlab.noduslux.core.DhcpOffer("192.168.1.23", "10.0.0.12", "255.255.255.0", "10.0.0.1", "10.0.0.1", 3600),
        )
        extras.listen = "192.168.1.57:5001"
        extras.iperfKbps = listOf(9800, 11200)
        extras.iperfResult = 10600
        extras.frames = List(214) { de.jamdevlab.noduslux.core.CapturedFrame(it * 1000L, 100, -50, ByteArray(24)) }
        extras.captureDropped = 12
        extras.beaconNames = listOf("Cafe", "Cafe-Guest")
        extras.pingHost = "192.168.1.1"
        extras.pingRtts = List(10) { if (it == 6) -1 else 12 + it * 3 }
        extras.roams = listOf(
            de.jamdevlab.noduslux.core.ModuleRoamEvent("aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:02", -78, -52, 11, 1450),
            de.jamdevlab.noduslux.core.ModuleRoamEvent("aa:bb:cc:dd:ee:02", "aa:bb:cc:dd:ee:02", -80, -61, 11, 3100),
        )
        extras.bleReports = List(8) { de.jamdevlab.noduslux.core.AdvReport(it * 100L, "aa:bb:cc:00:00:0${it % 4}", true, 0, -50 - it, byteArrayOf(2, 1, 6, 6, 9, 78, 111, 100, 117, 115)) }
        extras.heat = List(6) { i -> de.jamdevlab.noduslux.core.HeatRow(i * 10, (1..13).map { ch -> de.jamdevlab.noduslux.core.SurveyChannel(ch, 100, (ch * 7 + i * 5) % 90, 0) }) }
        customBytes = ByteArray(300_000); customName = "blink.bin"; customOffset = 0x10000
        extras.wlogSamples = List(120) { de.jamdevlab.noduslux.core.WlogSample(it, if (it in 60..64) 0 else -55 - (it % 17), 6, if (it % 29 == 0) -1 else 20 + (it * 7) % 60) }
    }

    @Test @Config(qualifiers = "de-w384dp-h2000dp-mdpi") fun moduleNetworkPage() {
        shot("module-network") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.NETWORK), null) }
    }

    @Test @Config(qualifiers = "de-w384dp-h2000dp-mdpi") fun moduleWlanPage() {
        shot("module-wlan") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.WLAN), null) }
    }

    @Test @Config(qualifiers = "de-w384dp-h2000dp-mdpi") fun moduleSenderPage() {
        shot("module-sender") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.SENDER), null) }
    }

    @Test @Config(qualifiers = "de-w384dp-h2000dp-mdpi") fun moduleProbePage() {
        shot("module-probe") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.PROBE), null) }
    }

    @Test @Config(qualifiers = "de-w384dp-h2000dp-mdpi") fun moduleBlePage() {
        shot("module-ble") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.BLE), null) }
    }

    @Test @Config(qualifiers = "de-w384dp-h1400dp-mdpi") fun moduleFirmwarePage() {
        shot("module-firmware") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.FIRMWARE).apply { kind = de.jamdevlab.noduslux.net.LinkKind.USB }, null) }
    }

    @Test fun moduleOverviewWithTools() {
        shot("module-overview") { de.jamdevlab.noduslux.ui.ModuleScreen(toolsModule(de.jamdevlab.noduslux.ui.ModulePage.OVERVIEW), null) }
    }

    @Test fun moduleOta() {
        val c = de.jamdevlab.noduslux.ui.ModuleController(MainScope(), app).apply {
            info = de.jamdevlab.noduslux.core.ModuleInfo("NodusLux", "esp32", "0.1.0", 1, "24:6f:28:aa:bb:cc", listOf("scan", "survey", "ap", "ota"))
            kind = de.jamdevlab.noduslux.net.LinkKind.BLE
            extras.otaProgress = 0.37f
        }
        shot("module-ota") { de.jamdevlab.noduslux.ui.ModuleScreen(c, null) }
    }

    @Test fun whois() {
        val c = de.jamdevlab.noduslux.ui.WhoisController(MainScope()).apply {
            query = "example.com"
            result = de.jamdevlab.noduslux.net.WhoisResult(
                "whois.verisign-grs.com",
                "Domain Name: EXAMPLE.COM\nRegistrar: RESERVED-Internet Assigned Numbers Authority\nCreation Date: 1995-08-14T04:00:00Z\n" +
                    "Registry Expiry Date: 2026-08-13T04:00:00Z\nName Server: A.IANA-SERVERS.NET\nName Server: B.IANA-SERVERS.NET\n>>> Last update of whois database <<<",
            )
        }
        shot("whois") { de.jamdevlab.noduslux.ui.WhoisScreen(c) {} }
    }

    @Test fun publicIp() {
        val c = de.jamdevlab.noduslux.ui.PublicIpController(MainScope()).apply {
            v4 = de.jamdevlab.noduslux.core.TraceInfo("203.0.113.7", "DE", "FRA", "off")
            done = true
        }
        shot("publicip") { de.jamdevlab.noduslux.ui.PublicIpScreen(c) {} }
    }

    @Test fun dnsBench() {
        fun s(n: String, a: String, t: List<Double>, u: List<Double>, f: Int) = de.jamdevlab.noduslux.core.ResolverStat(n, a, t, u, f)
        val c = de.jamdevlab.noduslux.ui.DnsBenchController(MainScope()) { emptyList() }.apply {
            stats = listOf(
                s("system", "192.168.1.1", listOf(2.1, 2.4, 3.0), listOf(24.0, 31.0), 0),
                s("Cloudflare", "1.1.1.1", listOf(11.0, 12.0, 13.5), listOf(22.0, 25.0), 0),
                s("Google", "8.8.8.8", listOf(60.0, 80.0, 70.0), listOf(120.0), 1),
                s("AdGuard", "94.140.14.14", listOf(190.0, 200.0, 210.0), listOf(300.0, 280.0), 0),
                s("Quad9", "9.9.9.9", emptyList(), emptyList(), 5),
            )
        }
        shot("dnsbench") { de.jamdevlab.noduslux.ui.DnsBenchScreen(c) {} }
    }

    @Test fun speedtest() {
        val c = de.jamdevlab.noduslux.ui.SpeedController(MainScope()).apply {
            down = 187.4; up = 42.9; latency = de.jamdevlab.noduslux.net.LatencyResult(14.0, 2.5)
        }
        shot("speedtest") { de.jamdevlab.noduslux.ui.SpeedScreen(c) {} }
    }

    @Config(qualifiers = "de-w384dp-h1300dp-mdpi")
    @Test fun speedtestProviders() {
        val c = de.jamdevlab.noduslux.ui.SpeedController(MainScope(), "file_ovh").apply { choosing = true }
        shot("speedtest-providers") { de.jamdevlab.noduslux.ui.SpeedScreen(c) {} }
    }

    @Test fun speedtestFile() {
        val c = de.jamdevlab.noduslux.ui.SpeedController(MainScope(), "file_ovh").apply {
            down = 91.3; latency = de.jamdevlab.noduslux.net.LatencyResult(22.0, 3.1)
        }
        shot("speedtest-file") { de.jamdevlab.noduslux.ui.SpeedScreen(c) {} }
    }

    @Config(qualifiers = "de-w384dp-h1000dp-mdpi")
    @Test fun wol() {
        val c = de.jamdevlab.noduslux.ui.WolController(MainScope()).apply {
            name = "Office PC"; mac = "AA:BB:CC:DD:EE:03"
            targets = listOf(
                de.jamdevlab.noduslux.core.WolTarget("NAS", "AA:BB:CC:DD:EE:01", "192.168.1.255", 9),
                de.jamdevlab.noduslux.core.WolTarget("Gaming PC with a very long name", "AA:BB:CC:DD:EE:02"),
            )
        }
        shot("wol") { de.jamdevlab.noduslux.ui.WolScreen(c, net) {} }
    }

    @Test fun iperf() {
        val c = de.jamdevlab.noduslux.ui.IperfController(MainScope()).apply {
            host = "192.168.1.20"
            samples = listOf(91.2, 93.8, 94.1, 93.9, 94.0, 94.2, 93.7, 94.0, 94.1, 93.9)
            result = 93.7
        }
        shot("iperf") { de.jamdevlab.noduslux.ui.IperfScreen(c) {} }
    }

    @Test fun traceAsn() {
        val dt = de.jamdevlab.noduslux.core.AsnInfo(64501, "EXAMPLE-ISP", "DE")
        val cf = de.jamdevlab.noduslux.core.AsnInfo(13335, "CLOUDFLARENET", "US")
        val c = de.jamdevlab.noduslux.ui.TraceController(MainScope()).apply {
            host = "one.one.one.one"
            hops = listOf(
                de.jamdevlab.noduslux.core.TraceHop(1, "192.168.1.1", 1.8, "router.lan"),
                de.jamdevlab.noduslux.core.TraceHop(2, "198.51.100.10", 9.4, null, dt),
                de.jamdevlab.noduslux.core.TraceHop(3, "198.51.100.20", 11.0, null, dt),
                de.jamdevlab.noduslux.core.TraceHop(4, "1.1.1.1", 12.0, "one.one.one.one", cf),
            )
            reached = true
        }
        shot("trace_asn") { de.jamdevlab.noduslux.ui.TraceScreen(c) {} }
    }

    @Test fun ipv6Check() {
        val c = de.jamdevlab.noduslux.ui.Ipv6Controller(MainScope()).apply {
            info = de.jamdevlab.noduslux.net.Ipv6Info(
                listOf(
                    de.jamdevlab.noduslux.core.V6Address("2a02:8071:1234:5600:a1b2:c3d4:e5f6:1234", de.jamdevlab.noduslux.core.V6Scope.GLOBAL, 64, true),
                    de.jamdevlab.noduslux.core.V6Address("2a02:8071:1234:5600:211:22ff:fe33:4455", de.jamdevlab.noduslux.core.V6Scope.GLOBAL, 64, false, true),
                    de.jamdevlab.noduslux.core.V6Address("fe80::211:22ff:fe33:4455", de.jamdevlab.noduslux.core.V6Scope.LINK_LOCAL, 64, false, true),
                ),
                defaultRoute = true, dns = listOf("fd00::3a10:d5ff:fe12:3456"),
            )
            reach = de.jamdevlab.noduslux.net.V6Reach(true, 18.0, "2a02:8071:1234:5600:a1b2:c3d4:e5f6:1234")
        }
        shot("ipv6") { de.jamdevlab.noduslux.ui.Ipv6Screen(c) {} }
    }

    @Test fun captivePortal() {
        val c = de.jamdevlab.noduslux.ui.CaptiveController(MainScope()).apply {
            http = de.jamdevlab.noduslux.net.CaptiveHttp(302, "http://login.hotel-wifi.example/portal?mac=aa")
            system = de.jamdevlab.noduslux.net.CaptiveFlags(captivePortal = true, validated = false)
        }
        shot("captive") { de.jamdevlab.noduslux.ui.CaptiveScreen(c) {} }
    }

    @Test fun dnsLeak() {
        val c = de.jamdevlab.noduslux.ui.DnsLeakController(MainScope()).apply {
            config = de.jamdevlab.noduslux.net.DnsConfig(listOf("100.100.100.100"), listOf("100.100.100.100"), true, null)
            report = de.jamdevlab.noduslux.core.LeakReport(
                de.jamdevlab.noduslux.core.LeakHost("198.51.100.30", "DE", 64500, "Example ISP"),
                listOf(
                    de.jamdevlab.noduslux.core.LeakHost("198.51.100.40", "DE", 13335, "Cloudflare Inc"),
                    de.jamdevlab.noduslux.core.LeakHost("198.51.100.41", "DE", 13335, "Cloudflare Inc"),
                ),
            )
        }
        shot("dnsleak") { de.jamdevlab.noduslux.ui.DnsLeakScreen(c) {} }
    }

    @Test fun ntp() {
        val c = de.jamdevlab.noduslux.ui.NtpController(MainScope()).apply {
            rows = listOf(
                de.jamdevlab.noduslux.ui.NtpRow("pool.ntp.org", de.jamdevlab.noduslux.core.NtpResult(12.0, 24.0, 2)),
                de.jamdevlab.noduslux.ui.NtpRow("time.cloudflare.com", de.jamdevlab.noduslux.core.NtpResult(-380.0, 31.0, 3)),
                de.jamdevlab.noduslux.ui.NtpRow("ptbtime1.ptb.de", null),
            )
        }
        shot("ntp") { de.jamdevlab.noduslux.ui.NtpScreen(c) {} }
    }

    @Test fun fritzMesh() {
        val c = fritz()
        shot("fritz-mesh", after = {
            c.results = mapOf(de.jamdevlab.noduslux.ui.FritzSection.MESH to de.jamdevlab.noduslux.ui.FritzResult.Mesh(de.jamdevlab.noduslux.core.Mesh.parse(de.jamdevlab.noduslux.core.MeshFixture.JSON)))
        }) { de.jamdevlab.noduslux.ui.FritzScreen(c, net) {} }
    }

    @Test fun wifiRoamingChips() {
        val c = wifiController()
        val ok = de.jamdevlab.noduslux.core.RoamingSupport(true, true, false)
        shot("wifi-roaming", after = {
            c.stop(); c.ownBssid = "own"; c.band = null; c.updated = 0
            c.nets = listOf(
                n("Home", "02:00:00:aa:bb:c1", -48, 6).copy(roaming = ok),
                n("Home", "02:00:01:01:02:03", -61, 1).copy(roaming = ok),
                n("Home", "own", -70, 11).copy(roaming = ok.copy(v = false)),
                n("Nachbar", "00:11:22:33:44:51", -74, 6).copy(roaming = de.jamdevlab.noduslux.core.RoamingSupport(false, false, false)),
                n("Cafe", "aa:bb:cc:dd:ee:f1", -80, 11),
            )
        }) { WifiScreen(c, {}) }
    }

    @Test fun roaming() {
        grant(android.Manifest.permission.ACCESS_FINE_LOCATION)
        val c = de.jamdevlab.noduslux.ui.RoamingController(MainScope(), WifiScanner(app))
        val a = "02:00:00:aa:bb:c1"; val b = "02:00:01:01:02:03"; val d = "02:00:00:aa:bb:d2"
        val log = de.jamdevlab.noduslux.core.RoamLog()
        (0 until 240).forEach { t ->
            val sample = when {
                t < 90 -> de.jamdevlab.noduslux.core.RoamSample(t * 1000L, a, -50 - t * 36 / 90, 866, 5180)
                t in 90..92 -> de.jamdevlab.noduslux.core.RoamSample(t * 1000L, null, null)
                t < 170 -> de.jamdevlab.noduslux.core.RoamSample(t * 1000L, b, -72 + (t - 93) * 20 / 77, 433, 5240)
                else -> de.jamdevlab.noduslux.core.RoamSample(t * 1000L, d, -55 - (t - 170) / 4, 144, 2437)
            }
            log.add(sample)
        }
        shot("roaming", after = {
            c.samples = log.samples.toList(); c.events = log.events.toList(); c.bssids = log.bssids()
            c.names = mapOf(a to "Home 5 GHz", b to "Home 5 GHz", d to "Home 2,4 GHz")
        }) { de.jamdevlab.noduslux.ui.RoamingScreen(c) {} }
    }
}
