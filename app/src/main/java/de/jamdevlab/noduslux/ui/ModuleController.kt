package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.ApClient
import de.jamdevlab.noduslux.core.FirmwareBundle
import de.jamdevlab.noduslux.core.FlashImage
import de.jamdevlab.noduslux.core.ModuleInfo
import de.jamdevlab.noduslux.core.ModuleMessage
import de.jamdevlab.noduslux.core.ModuleNet
import de.jamdevlab.noduslux.core.ModuleProtocol
import de.jamdevlab.noduslux.core.SurveyChannel
import de.jamdevlab.noduslux.net.BleModuleLink
import de.jamdevlab.noduslux.core.ModuleTools
import de.jamdevlab.noduslux.net.EspFlasher
import de.jamdevlab.noduslux.net.LinkKind
import de.jamdevlab.noduslux.net.ModuleClient
import de.jamdevlab.noduslux.net.UsbModuleLink
import de.jamdevlab.noduslux.net.UsbSerial
import de.jamdevlab.noduslux.ui.theme.NodusLux
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** The pages of the module screen: the overview and the tool groups behind it. In-screen navigation: the controller, and with it the link, stays alive. */
enum class ModulePage(val title: Int, val summary: Int) {
    OVERVIEW(R.string.tool_scan, 0),
    WLAN(R.string.module_page_wlan, R.string.module_page_wlan_summary),
    NETWORK(R.string.module_page_network, R.string.module_page_network_summary),
    PROBE(R.string.module_page_probe, R.string.module_page_probe_summary),
    BLE(R.string.module_page_ble, R.string.module_page_ble_summary),
    SENDER(R.string.module_page_sender, R.string.module_page_sender_summary),
    FIRMWARE(R.string.module_page_firmware, R.string.module_page_firmware_summary),
}

/** The ESP32 module: connection, channel survey, the module's own Wi-Fi scan and the test access point. */
class ModuleController(private val scope: CoroutineScope, private val app: Context) : Stoppable {
    var kind by mutableStateOf(LinkKind.USB)
    var connecting by mutableStateOf(false)
        private set
    var info by mutableStateOf<ModuleInfo?>(null)
    var page by mutableStateOf(ModulePage.OVERVIEW)
    var error by mutableStateOf<String?>(null)
    /** The command that is running ("scan", "survey", "ap", "clients"); one at a time, as the firmware does. */
    var busy by mutableStateOf<String?>(null)
        private set
    var nets by mutableStateOf<List<ModuleNet>>(emptyList())
    var survey by mutableStateOf<List<SurveyChannel>>(emptyList())
    var apOn by mutableStateOf(false)
    var apSsid by mutableStateOf("NodusLux-Test")
    var apPass by mutableStateOf("")
    var apChannel by mutableIntStateOf(6)
    var clients by mutableStateOf<List<ApClient>>(emptyList())
    /** Set while firmware is written over USB. */
    var flashStep by mutableStateOf<EspFlasher.Step?>(null)
    var flashProgress by mutableFloatStateOf(0f)
    /** Chip and USB ids of the last opened board, shown with errors. */
    var usbChip by mutableStateOf<String?>(null)
    /** The version just written, for the success line. */
    var flashedVersion by mutableStateOf<String?>(null)
    /** A firmware file picked for "flash your own firmware" and where it goes. */
    var customName by mutableStateOf<String?>(null)
    var customBytes by mutableStateOf<ByteArray?>(null)
    var customOffset by mutableIntStateOf(ModuleTools.APP_OFFSET)
    var flashedCustom by mutableStateOf(false)
    /** Set by [abort] so loops in the app (heatmap) end too. */
    @Volatile internal var aborted = false
    private var client: ModuleClient? = null
    /** Join, DHCP search, iperf sink, WoL relay, capture, test SSIDs and the update over BLE. */
    val extras = ModuleExtras(this, scope, app)
    /** Set right before the module restarts on purpose (after an update): the dropped link is expected. */
    internal var expectRestart = false

    /** The firmware inside the app (assets/firmware), null if the APK has none. */
    val bundle: FirmwareBundle? by lazy {
        try { FirmwareBundle.parse(app.assets.open("firmware/flash.json").bufferedReader().use { it.readText() }) } catch (_: IOException) { null }
    }
    private var job: Job? = null

    /**
     * Writes the bundled firmware over USB (first use or update), then connects again.
     * The ROM bootloader stays intact, so an interrupted write can simply be repeated.
     */
    fun flash(custom: List<FlashImage>? = null) {
        val b = bundle
        if ((b == null && custom == null) || flashStep != null || connecting) return
        val old = client
        job?.cancel(); reset()
        kind = LinkKind.USB
        error = null; flashedVersion = null; flashedCustom = false; flashProgress = 0f; flashStep = EspFlasher.Step.RESET
        job = scope.launch {
            var serial: UsbSerial? = null
            try {
                // The module link holds the USB port: end it first.
                if (old != null) {
                    withTimeoutOrNull(1_000) { try { old.call("stop", timeoutMs = 1_000) } catch (_: IOException) { null } }
                    old.close()
                }
                val images = custom ?: withContext(Dispatchers.IO) {
                    b!!.files.map { (offset, name) -> FlashImage(offset, app.assets.open("firmware/$name").use { it.readBytes() }) }
                }
                serial = UsbSerial.open(app, UsbSerial.find(app) ?: throw IOException("usb_none"))
                usbChip = serial.description
                EspFlasher(serial).flash(images) { step, p -> flashStep = step; flashProgress = p }
                serial.close(); serial = null
                flashStep = null
                if (custom != null) flashedCustom = true // not NodusLux firmware: nothing to connect to
                else {
                    flashedVersion = b!!.version
                    kotlinx.coroutines.delay(1_500) // the new firmware boots
                    connect()
                }
            } catch (e: IOException) {
                error = e.message
            } catch (_: SecurityException) {
                error = "permission"
            } finally {
                serial?.close()
                flashStep = null
            }
        }
    }

    fun connect() {
        if (connecting || client != null) return
        error = null; connecting = true
        job = scope.launch {
            var c: ModuleClient? = null
            try {
                val link = when (kind) {
                    LinkKind.USB -> UsbModuleLink(UsbSerial.open(app, UsbSerial.find(app) ?: throw IOException("usb_none")).also { usbChip = it.description })
                    LinkKind.BLE -> BleModuleLink.open(app, BleModuleLink.find(app) ?: throw IOException("ble_none"))
                }
                c = ModuleClient(link, scope)
                // A board that was just plugged in is still booting: ask a few times.
                var hello: ModuleMessage.Reply? = null
                for (attempt in 1..3) {
                    hello = try { c.call("hello", mapOf("proto" to ModuleProtocol.VERSION), 2_000) } catch (_: IOException) { null }
                    if (hello != null) break
                }
                info = hello?.takeIf { it.ok }?.let { ModuleProtocol.info(it.body) } ?: throw IOException("no_hello")
                client = c
                val connected = c
                scope.launch {
                    connected.closed.await()
                    connected.close() // a pulled cable leaves the USB port open otherwise
                    if (client !== connected) return@launch
                    reset()
                    if (expectRestart) {
                        expectRestart = false
                        kotlinx.coroutines.delay(4_000) // the new firmware boots and advertises again
                        connect()
                    } else error = "link_lost"
                }
            } catch (e: IOException) {
                error = e.message
            } catch (_: SecurityException) {
                error = "permission"
            } finally {
                if (c != null && client !== c) c.close() // failed, or cancelled while connecting
                connecting = false
            }
        }
    }

    /** Reads the file the user picked and guesses where it belongs; a file over 4 MB is no ESP32 image. */
    fun pickCustom(uri: android.net.Uri) {
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("save") }
                if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) throw IOException("bad_image")
                customBytes = bytes
                customName = uri.lastPathSegment?.substringAfterLast('/') ?: "firmware.bin"
                customOffset = ModuleTools.guessFlashOffset(bytes) ?: ModuleTools.APP_OFFSET
            } catch (e: IOException) { error = e.message }
        }
    }

    /** Writes the picked file over USB. An app image also gets the bundled `otadata` so the module boots that slot. */
    fun flashCustom() {
        val bytes = customBytes ?: return
        val extra = if (customOffset == ModuleTools.APP_OFFSET) bundle?.files?.firstOrNull { it.first == 0xd000 }?.second?.let { name ->
            FlashImage(0xd000, app.assets.open("firmware/$name").use { it.readBytes() })
        } else null
        flash(listOfNotNull(extra, FlashImage(customOffset, bytes)))
    }

    internal fun run(name: String, block: suspend (ModuleClient) -> Unit) {
        val c = client ?: return
        if (busy != null) return
        busy = name; error = null; aborted = false
        scope.launch {
            try { block(c) } catch (e: IOException) { error = e.message } finally { busy = null }
        }
    }

    internal fun ModuleMessage.Reply.check() = also { if (!ok) throw IOException(error ?: "failed") }

    /** Ends a running iperf, capture or test SSIDs; the firmware accepts `stop` while busy. */
    fun abort() {
        aborted = true
        val c = client ?: return
        scope.launch { try { c.call("stop", timeoutMs = 2_000) } catch (_: IOException) { } }
    }

    fun scan() = run("scan") { c ->
        val found = mutableListOf<ModuleNet>()
        c.call("scan", timeoutMs = 15_000) { e -> if (e.name == "net") found += ModuleProtocol.net(e.body) }.check()
        nets = found.sortedByDescending { it.rssi }
    }

    fun survey() = run("survey") { c ->
        survey = emptyList()
        c.call("survey", mapOf("dwell" to DWELL_MS), timeoutMs = 13L * DWELL_MS + 5_000) { e ->
            if (e.name == "survey") survey = survey + ModuleProtocol.survey(e.body)
        }.check()
    }

    fun apStart() = run("ap") { c ->
        c.call("ap_start", mapOf("ssid" to apSsid.trim(), "pass" to apPass.ifEmpty { null }, "ch" to apChannel, "minutes" to AP_MINUTES)).check()
        apOn = true; clients = emptyList()
    }

    fun apStop() = run("ap") { c -> c.call("ap_stop").check(); apOn = false; clients = emptyList() }

    /** Stores a new name on the module (cap `name`); an empty one restores the default. */
    fun rename(name: String) = run("name") { c ->
        val r = c.call("name", mapOf("name" to name.trim())).check()
        info = info?.copy(name = r.body.optString("name", name))
    }

    fun refreshClients() = run("clients") { c -> clients = ModuleProtocol.clients(c.call("ap_clients").check().body) }

    /** Leaving the screen ends everything on the module too (survey, access point) and drops the link. */
    override fun stop() {
        job?.cancel(); job = null
        val c = client
        reset()
        if (c != null) scope.launch {
            withTimeoutOrNull(1_000) { try { c.call("stop", timeoutMs = 1_000) } catch (_: IOException) { null } }
            c.close()
        }
    }

    private fun reset() {
        client = null; info = null; page = ModulePage.OVERVIEW; busy = null; apOn = false; clients = emptyList()
        extras.clear()
        connecting = false; flashStep = null
    }

    companion object {
        const val DWELL_MS = 200
        const val AP_MINUTES = 10
    }
}
