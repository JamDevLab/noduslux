package de.jamdevlab.noduslux.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.CapturedFrame
import de.jamdevlab.noduslux.core.DhcpOffer
import de.jamdevlab.noduslux.core.ModuleInfo
import de.jamdevlab.noduslux.core.ModuleJoin
import de.jamdevlab.noduslux.core.ModuleProtocol
import de.jamdevlab.noduslux.core.ModuleTools
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.WlogSample
import de.jamdevlab.noduslux.core.AdvReport
import de.jamdevlab.noduslux.core.HeatRow
import de.jamdevlab.noduslux.core.ModuleRoamEvent
import de.jamdevlab.noduslux.core.SurveyChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** The module tools beyond protocol 1's first set; each runs only while the module reports it in `caps`. */
class ModuleExtras(private val m: ModuleController, private val scope: CoroutineScope, private val app: Context) {
    var ssid by mutableStateOf("")
    /** Only in memory and on the module (RAM); never stored. */
    var pass by mutableStateOf("")
    var joined by mutableStateOf<ModuleJoin?>(null)
    var offers by mutableStateOf<List<DhcpOffer>?>(null)
    var listen by mutableStateOf<String?>(null)
    var iperfKbps by mutableStateOf<List<Long>>(emptyList())
    var iperfResult by mutableStateOf<Long?>(null)
    var wolMac by mutableStateOf("")
    var wolSent by mutableStateOf(false)
    var captureChannel by mutableIntStateOf(6)
    var captureFilter by mutableStateOf("mgmt")
    var frames by mutableStateOf<List<CapturedFrame>>(emptyList())
    var captureDropped by mutableStateOf<Long?>(null)
    private var captureStart = 0L
    var beaconNames by mutableStateOf(listOf("NodusLux-Test"))
    var beaconChannel by mutableIntStateOf(6)
    var wlogMinutes by mutableIntStateOf(5)
    var wlogEvery by mutableIntStateOf(2)
    var wlogSamples by mutableStateOf<List<WlogSample>>(emptyList())
    private var wlogUsedEvery = 2
    var pingHost by mutableStateOf("")
    var pingCount by mutableIntStateOf(10)
    /** Round trips in tenths of a millisecond, -1 lost. */
    var pingRtts by mutableStateOf<List<Int>>(emptyList())
    var roamMinutes by mutableIntStateOf(10)
    var roams by mutableStateOf<List<ModuleRoamEvent>>(emptyList())
    var roamDone by mutableStateOf(false)
    var bleSeconds by mutableIntStateOf(20)
    var bleActive by mutableStateOf(false)
    var bleReports by mutableStateOf<List<AdvReport>>(emptyList())
    var bleDropped by mutableStateOf<Long?>(null)
    private var bleStart = 0L
    var heatMinutes by mutableIntStateOf(2)
    var heatEvery by mutableIntStateOf(10)
    var heat by mutableStateOf<List<HeatRow>>(emptyList())
    /** 0..1 while an update goes over BLE. */
    var otaProgress by mutableStateOf<Float?>(null)

    fun join() = m.run("join") { c ->
        joined = ModuleTools.join(with(m) { c.call("join", mapOf("ssid" to ssid.trim(), "pass" to pass), timeoutMs = 25_000).check() }.body)
        pass = ""
    }

    fun leave() = m.run("join") { c -> with(m) { c.call("leave").check() }; joined = null; offers = null }

    fun dhcp() = m.run("dhcp") { c ->
        val found = mutableListOf<DhcpOffer>()
        offers = null
        with(m) { c.call("dhcp", mapOf("wait" to 3_000), timeoutMs = 10_000) { e -> if (e.name == "dhcp") found += ModuleTools.dhcp(e.body) }.check() }
        offers = found
    }

    fun iperf() = m.run("iperf") { c ->
        listen = null; iperfKbps = emptyList(); iperfResult = null
        val r = with(m) {
            c.call("iperf", mapOf("wait" to 60), timeoutMs = 200_000) { e ->
                when (e.name) {
                    "listen" -> listen = e.body.optString("ip") + ":" + e.body.optInt("port")
                    "iperf" -> iperfKbps = iperfKbps + e.body.optLong("kbps")
                }
            }.check()
        }
        iperfResult = r.body.optLong("kbps")
    }

    fun wol() = m.run("wol") { c -> wolSent = false; with(m) { c.call("wol", mapOf("mac" to wolMac.trim().replace('-', ':'))).check() }; wolSent = true }

    fun capture() = m.run("pcap") { c ->
        val got = mutableListOf<CapturedFrame>()
        frames = emptyList(); captureDropped = null
        captureStart = System.currentTimeMillis()
        val r = with(m) {
            c.call("pcap", mapOf("ch" to captureChannel, "filter" to captureFilter, "seconds" to CAPTURE_SECONDS, "max" to CAPTURE_MAX), timeoutMs = CAPTURE_SECONDS * 1000L + 10_000) { e ->
                if (e.name == "pkt") ModuleTools.frame(e.body)?.let { got += it; if (got.size % 10 == 0) frames = got.toList() }
            }.check()
        }
        frames = got.toList()
        captureDropped = r.body.optLong("dropped")
    }

    fun savePcap(uri: Uri) {
        val data = ModuleTools.pcap(frames, captureStart)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri)?.use { it.write(data) } ?: throw IOException("save") }
            } catch (e: IOException) { m.error = e.message }
        }
    }

    fun wlog() = m.run("wlog") { c ->
        wlogSamples = emptyList(); wlogUsedEvery = wlogEvery
        with(m) {
            c.call("wlog", mapOf("minutes" to wlogMinutes, "every" to wlogEvery), timeoutMs = wlogMinutes * 60_000L + 15_000) { e ->
                if (e.name == "wlog") wlogSamples = wlogSamples + ModuleTools.wlogSample(e.body)
            }.check()
        }
    }

    fun saveWlog(uri: Uri) {
        val data = ModuleTools.wlogCsv(wlogSamples, wlogUsedEvery).encodeToByteArray()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri)?.use { it.write(data) } ?: throw IOException("save") }
            } catch (e: IOException) { m.error = e.message }
        }
    }

    fun ping() = m.run("ping") { c ->
        pingRtts = emptyList()
        with(m) { c.call("ping", mapOf("host" to pingHost.trim(), "count" to pingCount), timeoutMs = pingCount * 1_300L + 10_000) { e -> if (e.name == "ping") pingRtts = pingRtts + e.body.optInt("rtt", -1) }.check() }
    }

    fun roam() = m.run("roam") { c ->
        roams = emptyList(); roamDone = false
        with(m) { c.call("roam", mapOf("minutes" to roamMinutes), timeoutMs = roamMinutes * 60_000L + 15_000) { e -> if (e.name == "roam") roams = roams + ModuleTools.roam(e.body) }.check() }
        roamDone = true
    }

    fun bleScan() = m.run("blescan") { c ->
        val got = mutableListOf<AdvReport>()
        bleReports = emptyList(); bleDropped = null; bleStart = System.currentTimeMillis()
        val r = with(m) {
            c.call("blescan", mapOf("seconds" to bleSeconds, "max" to BLE_MAX, "active" to if (bleActive) 1 else 0), timeoutMs = bleSeconds * 1000L + 10_000) { e ->
                if (e.name == "adv") ModuleTools.adv(e.body)?.let { got += it; if (got.size % 5 == 0) bleReports = got.toList() }
            }.check()
        }
        bleReports = got.toList(); bleDropped = r.body.optLong("dropped")
    }

    fun saveBlePcap(uri: Uri) = write(uri, ModuleTools.blePcap(bleReports, bleStart))

    /** Channel heatmap: the app repeats the module's `survey` every [heatEvery] seconds for [heatMinutes] minutes. */
    fun heatmap() = m.run("heat") { c ->
        heat = emptyList()
        val start = System.currentTimeMillis()
        while (!m.aborted && System.currentTimeMillis() - start < heatMinutes * 60_000L) {
            val tick = System.currentTimeMillis()
            val row = mutableListOf<SurveyChannel>()
            with(m) { c.call("survey", mapOf("dwell" to ModuleController.DWELL_MS), timeoutMs = 13L * ModuleController.DWELL_MS + 5_000) { e -> if (e.name == "survey") row += ModuleProtocol.survey(e.body) }.check() }
            if (m.aborted) break
            heat = heat + HeatRow(((tick - start) / 1000).toInt(), row)
            while (!m.aborted && System.currentTimeMillis() - tick < heatEvery * 1000L) kotlinx.coroutines.delay(200)
        }
    }

    private fun write(uri: Uri, data: ByteArray) = scope.launch {
        try {
            withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri)?.use { it.write(data) } ?: throw IOException("save") }
        } catch (e: IOException) { m.error = e.message }
    }

    fun beacon() = m.run("beacon") { c ->
        // Old firmware (< 0.2.1) ignores "ssids" and builds ssid-1..ssid-n from "ssid" + "count".
        val names = beaconNames.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { return@run }
        with(m) { c.call("beacon", mapOf("ssids" to names, "ssid" to names.first(), "count" to names.size, "ch" to beaconChannel, "minutes" to BEACON_MINUTES), timeoutMs = BEACON_MINUTES * 60_000L + 10_000).check() }
    }

    /** Writes the bundled app image into the module's other slot over the protocol; the module checks it and restarts. */
    fun update() {
        val file = m.bundle?.files?.firstOrNull { it.first == ModuleTools.APP_OFFSET }?.second ?: return
        m.run("ota") { c ->
            otaProgress = 0f
            try {
                val image = withContext(Dispatchers.IO) { app.assets.open("firmware/$file").use { it.readBytes() } }
                val begin = with(m) { c.call("ota_begin", mapOf("size" to image.size), timeoutMs = 60_000).check() } // erasing takes a while
                val chunks = ModuleTools.otaChunks(image, begin.body.optInt("chunk", 512))
                chunks.forEachIndexed { seq, d ->
                    val args = mapOf("seq" to seq, "d" to d)
                    // One retry: the firmware acknowledges a repeated chunk without writing it twice.
                    val r = try { c.call("ota_data", args, timeoutMs = 5_000) } catch (_: IOException) { c.call("ota_data", args, timeoutMs = 5_000) }
                    with(m) { r.check() }
                    otaProgress = (seq + 1f) / chunks.size
                }
                m.expectRestart = true
                with(m) { c.call("ota_end", timeoutMs = 30_000).check() }
            } catch (e: IOException) {
                m.expectRestart = false
                runCatching { c.call("ota_abort", timeoutMs = 2_000) }
                throw e
            } finally {
                otaProgress = null
            }
        }
    }

    fun clear() {
        joined = null; offers = null; listen = null; iperfKbps = emptyList(); iperfResult = null; wolSent = false; otaProgress = null; wlogSamples = emptyList()
        pingRtts = emptyList(); roams = emptyList(); roamDone = false; bleReports = emptyList(); heat = emptyList()
    }

    companion object {
        const val CAPTURE_SECONDS = 30
        const val CAPTURE_MAX = 2000
        const val BEACON_MINUTES = 2
        const val BLE_MAX = 600
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ChannelChips(selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 6, 11).forEach { ch -> FilterChip(selected = selected == ch, onClick = { onSelect(ch) }, label = { Text(stringResource(R.string.net_channel, ch)) }) }
    }
}

/** Start button, or a stop button while [name] runs on the module. */
@Composable
private fun RunButton(c: ModuleController, name: String, label: String, enabled: Boolean = true, onStart: () -> Unit) {
    if (c.busy == name) OutlinedButton(onClick = c::abort, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.stop)) }
    else Button(onClick = onStart, enabled = c.busy == null && enabled, modifier = Modifier.heightIn(min = 44.dp)) { Text(label) }
}

@Composable
internal fun JoinCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_join)) {
        val j = x.joined
        if (j == null) {
            Hint(stringResource(R.string.module_join_hint))
            OutlinedTextField(x.ssid, { x.ssid = it.take(32) }, label = { Text(stringResource(R.string.module_ap_ssid)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                x.pass, { x.pass = it.take(64) }, singleLine = true,
                label = { Text(stringResource(R.string.module_ap_pass)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = x::join, enabled = c.busy == null && x.ssid.isNotBlank(), modifier = Modifier.heightIn(min = 44.dp)) {
                Text(stringResource(if (c.busy == "join") R.string.module_joining else R.string.module_join_start))
            }
        } else {
            QualityLabel(QualityScale.wifiRssi(j.rssi), stringResource(R.string.module_joined, j.ssid, j.rssi), compact = true)
            Text("IP ${j.ip} · Gateway ${j.gateway}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Hint(stringResource(R.string.net_channel, j.channel) + " · DNS ${j.dns} · ${j.bssid}")
            OutlinedButton(onClick = x::leave, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_leave)) }
        }
    }
}

@Composable
internal fun DhcpCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_dhcp)) {
        Hint(stringResource(R.string.module_dhcp_hint))
        RunButton(c, "dhcp", stringResource(R.string.module_dhcp_start), onStart = x::dhcp)
        x.offers?.let { offers ->
            val servers = offers.map { it.server }.distinct().size
            QualityLabel(
                ModuleTools.dhcpQuality(offers),
                when (servers) {
                    0 -> stringResource(R.string.module_dhcp_none)
                    1 -> stringResource(R.string.module_dhcp_one)
                    else -> stringResource(R.string.module_dhcp_many, servers)
                },
            )
            offers.forEach { o ->
                Column {
                    Text(stringResource(R.string.module_dhcp_server, o.server), style = MaterialTheme.typography.bodyLarge)
                    Hint(stringResource(R.string.module_dhcp_offer, o.offer, o.router, o.dns, o.leaseSeconds / 3600))
                }
            }
        }
    }
}

@Composable
internal fun IperfCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_iperf)) {
        Hint(stringResource(R.string.module_iperf_hint))
        RunButton(c, "iperf", stringResource(R.string.module_iperf_start), onStart = x::iperf)
        x.listen?.takeIf { c.busy == "iperf" }?.let { Text(stringResource(R.string.module_iperf_listen, it), style = MaterialTheme.typography.bodyLarge) }
        x.iperfKbps.lastOrNull()?.let { Text(stringResource(R.string.module_iperf_rate, it / 1000.0), style = MaterialTheme.typography.bodyMedium) }
        x.iperfResult?.let { Text(stringResource(R.string.module_iperf_result, it / 1000.0), style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
internal fun WolCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_wol)) {
        Hint(stringResource(R.string.module_wol_hint))
        val ok = ModuleTools.isMac(x.wolMac)
        OutlinedTextField(
            x.wolMac, { x.wolMac = it.take(17); x.wolSent = false }, singleLine = true, isError = x.wolMac.isNotEmpty() && !ok,
            label = { Text("MAC") }, placeholder = { Text("aa:bb:cc:dd:ee:ff") }, modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = x::wol, enabled = c.busy == null && ok, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_wol_send)) }
            if (x.wolSent) QualityLabel(Quality.GOOD, stringResource(R.string.module_wol_sent), compact = true)
        }
    }
}

@Composable
internal fun CaptureCard(c: ModuleController, x: ModuleExtras) {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.tcpdump.pcap")) { uri -> uri?.let(x::savePcap) }
    SectionCard(stringResource(R.string.module_pcap)) {
        Hint(stringResource(R.string.module_pcap_hint, ModuleExtras.CAPTURE_SECONDS))
        ChannelChips(x.captureChannel) { x.captureChannel = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("mgmt" to R.string.module_pcap_mgmt, "data" to R.string.module_pcap_data, "all" to R.string.module_pcap_all).forEach { (key, label) ->
                FilterChip(selected = x.captureFilter == key, onClick = { x.captureFilter = key }, label = { Text(stringResource(label)) })
            }
        }
        RunButton(c, "pcap", stringResource(R.string.module_pcap_start), enabled = !c.apOn, onStart = x::capture)
        if (x.frames.isNotEmpty() || c.busy == "pcap") Text(stringResource(R.string.module_pcap_count, x.frames.size), style = MaterialTheme.typography.bodyLarge)
        x.captureDropped?.takeIf { it > 0 }?.let { QualityLabel(Quality.FAIR, stringResource(R.string.module_pcap_dropped, it), compact = true) }
        if (x.frames.isNotEmpty() && c.busy != "pcap") {
            OutlinedButton(onClick = { save.launch("noduslux-ch${x.captureChannel}.pcap") }, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(stringResource(R.string.module_pcap_save))
            }
        }
    }
}

@Composable
internal fun BeaconCard(c: ModuleController, x: ModuleExtras, oldFirmware: Boolean) {
    SectionCard(stringResource(R.string.module_beacon)) {
        Hint(stringResource(R.string.module_beacon_hint, ModuleExtras.BEACON_MINUTES))
        if (oldFirmware) Hint(stringResource(R.string.module_beacon_old_firmware))
        x.beaconNames.forEachIndexed { i, name ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { v -> x.beaconNames = x.beaconNames.toMutableList().also { it[i] = limitBytes(v, 32) } },
                    label = { Text(stringResource(R.string.module_ap_ssid) + " ${i + 1}") }, singleLine = true, modifier = Modifier.weight(1f),
                )
                if (x.beaconNames.size > 1) TextButton(onClick = { x.beaconNames = x.beaconNames.filterIndexed { j, _ -> j != i } }) { Text(stringResource(R.string.module_beacon_remove)) }
            }
        }
        if (x.beaconNames.size < 4) OutlinedButton(onClick = { x.beaconNames = x.beaconNames + "" }) { Text(stringResource(R.string.module_beacon_add)) }
        ChannelChips(x.beaconChannel) { x.beaconChannel = it }
        val free = !c.apOn && x.joined == null
        RunButton(c, "beacon", stringResource(R.string.module_beacon_start), enabled = free && x.beaconNames.any { it.isNotBlank() }, onStart = x::beacon)
        if (!free) Hint(stringResource(R.string.module_beacon_busy))
        if (c.busy == "beacon") QualityLabel(Quality.FAIR, stringResource(R.string.module_beacon_running), compact = true)
    }
}

/** An SSID is at most [max] bytes in UTF-8. */
internal fun limitBytes(s: String, max: Int): String {
    var out = s
    while (out.toByteArray().size > max) out = out.dropLast(1)
    return out
}

@Composable
internal fun WlogCard(c: ModuleController, x: ModuleExtras) {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(x::saveWlog) }
    SectionCard(stringResource(R.string.module_wlog)) {
        Hint(stringResource(R.string.module_wlog_hint))
        val running = c.busy == "wlog"
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_wlog_minutes), style = MaterialTheme.typography.labelLarge)
            listOf(1, 5, 15, 30).forEach { m -> FilterChip(selected = x.wlogMinutes == m, onClick = { x.wlogMinutes = m }, enabled = !running, label = { Text("$m") }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_wlog_every), style = MaterialTheme.typography.labelLarge)
            listOf(1, 2, 5, 10).forEach { e -> FilterChip(selected = x.wlogEvery == e, onClick = { x.wlogEvery = e }, enabled = !running, label = { Text("$e") }) }
        }
        RunButton(c, "wlog", stringResource(R.string.module_wlog_start), enabled = x.joined != null, onStart = x::wlog)
        if (x.joined == null) Hint(stringResource(R.string.module_wlog_join))
        val samples = x.wlogSamples
        if (samples.isNotEmpty()) {
            val st = ModuleTools.wlogStats(samples)
            Text(stringResource(R.string.module_wlog_count, samples.size), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QualityLabel(QualityScale.packetLossPercent(st.lossPercent), stringResource(R.string.module_wlog_loss, st.lossPercent), compact = true)
                st.rssiAvg?.let { QualityLabel(QualityScale.wifiRssi(it), "$it dBm", compact = true) }
            }
            st.rttAvg?.let { avg ->
                QualityLabel(QualityScale.latencyMs(avg), stringResource(R.string.module_wlog_rtt, st.rttMin!!, avg, st.rttMax!!), compact = true)
            }
            val rtt = samples.map { if (it.lost) null else it.rttTenths / 10.0 }
            Text(stringResource(R.string.module_wlog_rtt_chart), style = MaterialTheme.typography.labelMedium)
            LineChart(rtt, 0.0, maxOf(5.0, (rtt.filterNotNull().maxOrNull() ?: 0.0) * 1.15), stringResource(R.string.module_wlog_rtt_desc, samples.size))
            Text(stringResource(R.string.module_wlog_rssi_chart), style = MaterialTheme.typography.labelMedium)
            LineChart(samples.map { if (it.rssi == 0) null else it.rssi.toDouble() }, -100.0, -30.0, stringResource(R.string.module_wlog_rssi_desc, samples.size))
            if (!running) OutlinedButton(onClick = { save.launch("noduslux-wlog.csv") }, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_wlog_save)) }
        }
    }
}

/** Line over [values] from [lo] (bottom) to [hi] (top); null is a lost sample, drawn as a tick at the bottom in the error color (the numbers above carry the same information). */
@Composable
internal fun LineChart(values: List<Double?>, lo: Double, hi: Double, desc: String) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val err = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxWidth().height(90.dp).semantics { contentDescription = desc }) {
        listOf(0.25f, 0.5f, 0.75f).forEach { f -> drawLine(grid, Offset(0f, size.height * f), Offset(size.width, size.height * f), 1.dp.toPx()) }
        val step = if (values.size > 1) size.width / (values.size - 1) else 0f
        fun y(v: Double) = (size.height - ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0) * size.height).toFloat()
        val path = Path()
        var pen = false
        values.forEachIndexed { i, v ->
            val xi = i * step
            if (v == null) {
                pen = false
                drawLine(err, Offset(xi, size.height - 10.dp.toPx()), Offset(xi, size.height), 2.dp.toPx())
            } else {
                if (pen) path.lineTo(xi, y(v)) else path.moveTo(xi, y(v))
                pen = true
                if ((i == 0 || values[i - 1] == null) && (i == values.lastIndex || values[i + 1] == null)) drawCircle(line, 2.5.dp.toPx(), Offset(xi, y(v)))
            }
        }
        drawPath(path, line, style = Stroke(2.dp.toPx()))
    }
}

@Composable
internal fun PingCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_ping)) {
        Hint(stringResource(R.string.module_ping_hint))
        OutlinedTextField(x.pingHost, { x.pingHost = it.take(63) }, label = { Text(stringResource(R.string.module_ping_host)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_ping_count), style = MaterialTheme.typography.labelLarge)
            listOf(4, 10, 20).forEach { n -> FilterChip(selected = x.pingCount == n, onClick = { x.pingCount = n }, enabled = c.busy != "ping", label = { Text("$n") }) }
        }
        RunButton(c, "ping", stringResource(R.string.module_ping_start), enabled = x.joined != null && x.pingHost.isNotBlank(), onStart = x::ping)
        if (x.joined == null) Hint(stringResource(R.string.module_wlog_join))
        val ok = x.pingRtts.filter { it >= 0 }
        if (x.pingRtts.isNotEmpty()) {
            val loss = 100.0 * (x.pingRtts.size - ok.size) / x.pingRtts.size
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QualityLabel(QualityScale.packetLossPercent(loss), stringResource(R.string.module_wlog_loss, loss), compact = true)
                if (ok.isNotEmpty()) QualityLabel(QualityScale.latencyMs(ok.average() / 10), stringResource(R.string.module_wlog_rtt, ok.min() / 10.0, ok.average() / 10, ok.max() / 10.0), compact = true)
            }
            LineChart(x.pingRtts.map { if (it < 0) null else it / 10.0 }, 0.0, maxOf(5.0, (ok.maxOrNull() ?: 0) / 10.0 * 1.15), stringResource(R.string.module_wlog_rtt_desc, x.pingRtts.size))
        }
    }
}

@Composable
internal fun RoamCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_roam)) {
        Hint(stringResource(R.string.module_roam_hint))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_wlog_minutes), style = MaterialTheme.typography.labelLarge)
            listOf(5, 10, 30).forEach { n -> FilterChip(selected = x.roamMinutes == n, onClick = { x.roamMinutes = n }, enabled = c.busy != "roam", label = { Text("$n") }) }
        }
        RunButton(c, "roam", stringResource(R.string.module_roam_start), enabled = x.joined != null, onStart = x::roam)
        if (x.joined == null) Hint(stringResource(R.string.module_wlog_join))
        if (x.roams.isEmpty() && (c.busy == "roam" || x.roamDone)) Text(stringResource(R.string.module_roam_none), style = MaterialTheme.typography.bodyMedium)
        x.roams.forEach { r ->
            Column {
                Text(if (r.from == r.to) stringResource(R.string.module_roam_reconnect, r.to) else "${r.from} → ${r.to}", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint(stringResource(R.string.module_roam_row, r.rssiBefore, r.rssiAfter, r.channel, r.gapMs))
            }
        }
    }
}

@Composable
internal fun BleScanCard(c: ModuleController, x: ModuleExtras) {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.tcpdump.pcap")) { uri -> uri?.let(x::saveBlePcap) }
    SectionCard(stringResource(R.string.module_blescan)) {
        Hint(stringResource(R.string.module_blescan_hint))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_blescan_seconds), style = MaterialTheme.typography.labelLarge)
            listOf(10, 20, 60).forEach { n -> FilterChip(selected = x.bleSeconds == n, onClick = { x.bleSeconds = n }, enabled = c.busy != "blescan", label = { Text("$n") }) }
        }
        FilterChip(selected = x.bleActive, onClick = { x.bleActive = !x.bleActive }, enabled = c.busy != "blescan", label = { Text(stringResource(R.string.module_blescan_active)) })
        RunButton(c, "blescan", stringResource(R.string.module_blescan_start), onStart = x::bleScan)
        if (x.bleReports.isNotEmpty()) Text(stringResource(R.string.module_blescan_count, x.bleReports.size), style = MaterialTheme.typography.bodyLarge)
        x.bleDropped?.takeIf { it > 0 }?.let { QualityLabel(Quality.FAIR, stringResource(R.string.module_pcap_dropped, it), compact = true) }
        if (x.bleReports.isNotEmpty() && c.busy != "blescan") OutlinedButton(onClick = { save.launch("noduslux-ble.pcap") }, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.module_pcap_save)) }
    }
    val devices = x.bleReports.takeIf { it.isNotEmpty() }?.let { ModuleTools.advDevices(it) }.orEmpty()
    var selected by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    if (devices.isNotEmpty()) DeviceList(devices, selected) { selected = if (selected == it) null else it }
    devices.firstOrNull { it.address == selected }?.raw?.let { raw ->
        SectionCard(stringResource(R.string.module_blescan_raw)) { Text(raw.joinToString(" ") { "%02x".format(it) }, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
    }
}

@Composable
internal fun HeatCard(c: ModuleController, x: ModuleExtras) {
    SectionCard(stringResource(R.string.module_heat)) {
        Hint(stringResource(R.string.module_heat_hint))
        val running = c.busy == "heat"
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_wlog_minutes), style = MaterialTheme.typography.labelLarge)
            listOf(1, 2, 5, 10).forEach { n -> FilterChip(selected = x.heatMinutes == n, onClick = { x.heatMinutes = n }, enabled = !running, label = { Text("$n") }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.module_wlog_every), style = MaterialTheme.typography.labelLarge)
            listOf(5, 10, 30, 60).forEach { n -> FilterChip(selected = x.heatEvery == n, onClick = { x.heatEvery = n }, enabled = !running, label = { Text("$n") }) }
        }
        RunButton(c, "heat", stringResource(R.string.module_heat_start), enabled = !c.apOn, onStart = x::heatmap)
        if (c.apOn) Hint(stringResource(R.string.module_channels_ap))
        if (x.heat.isNotEmpty()) Heatmap(x.heat, x.heatEvery)
    }
}

/** Channels (rows) over time (columns, scrolls sideways); every cell shows its percentage, the shade only helps the eye. */
@Composable
private fun Heatmap(rows: List<HeatRow>, every: Int) {
    val channels = (1..13).toList()
    val cell = 34.dp
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface)
    val shade = MaterialTheme.colorScheme.primary
    val desc = stringResource(R.string.module_heat_desc, rows.size, every)
    Row(Modifier.semantics { contentDescription = desc }) {
        Column {
            channels.forEach { ch -> Text(stringResource(R.string.net_channel, ch), style = MaterialTheme.typography.labelSmall, modifier = Modifier.height(22.dp).width(52.dp), maxLines = 1) }
            Text("", Modifier.height(16.dp))
        }
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState(Int.MAX_VALUE))) {
            Canvas(Modifier.width(cell * rows.size).height(22.dp * channels.size + 16.dp)) {
                rows.forEachIndexed { i, row ->
                    channels.forEachIndexed { j, ch ->
                        val busy = row.channels.firstOrNull { it.channel == ch }?.busyPercent
                        val tl = Offset(i * cell.toPx(), j * 22.dp.toPx())
                        if (busy != null) {
                            drawRect(shade.copy(alpha = 0.06f + 0.5f * busy / 100f), tl + Offset(1f, 1f), androidx.compose.ui.geometry.Size(cell.toPx() - 2f, 22.dp.toPx() - 2f))
                            val t = measurer.measure("$busy", style)
                            drawText(t, topLeft = tl + Offset((cell.toPx() - t.size.width) / 2, (22.dp.toPx() - t.size.height) / 2))
                        }
                    }
                    if (i % 2 == 0) {
                        val t = measurer.measure("${row.second}s", style)
                        drawText(t, topLeft = Offset(i * cell.toPx(), 22.dp.toPx() * channels.size))
                    }
                }
            }
        }
    }
}
