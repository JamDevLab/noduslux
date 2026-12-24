package de.jamdevlab.noduslux.ui

import kotlinx.coroutines.isActive
import android.Manifest
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.RoamEvent
import de.jamdevlab.noduslux.core.RoamLog
import de.jamdevlab.noduslux.core.RoamNames
import de.jamdevlab.noduslux.core.RoamSample
import de.jamdevlab.noduslux.net.WifiScanner
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Samples the phone's own Wi-Fi connection once a second while the user walks around, until stopped or after 30 minutes.
 * Only the current connection is read; no scan is started, so nothing is throttled.
 */
class RoamingController(private val scope: CoroutineScope, private val scanner: WifiScanner) : Stoppable {
    var samples by mutableStateOf<List<RoamSample>>(emptyList())
        internal set
    var events by mutableStateOf<List<RoamEvent>>(emptyList())
        internal set
    /** BSSID in order of first appearance. */
    var bssids by mutableStateOf<List<String>>(emptyList())
        internal set
    /** BSSID to "SSID band" from the latest scan results. */
    var names by mutableStateOf<Map<String, String>>(emptyMap())
        internal set
    var running by mutableStateOf(false)
        internal set
    private var job: Job? = null

    fun start() {
        if (running) return
        val log = RoamLog()
        samples = emptyList(); events = emptyList(); bssids = emptyList(); running = true
        job = scope.launch {
            try {
                repeat(MAX_SECONDS) { n ->
                    log.add(scanner.sample())
                    samples = log.samples.toList(); events = log.events.toList(); bssids = log.bssids()
                    // The scan cache changes slowly; reading it every 30 s is enough to name new BSSIDs.
                    if (n % 30 == 0 || bssids.any { it !in names }) {
                        val nets = try { scanner.results() } catch (_: SecurityException) { emptyList() }
                        names = bssids.mapNotNull { b -> RoamNames.name(b, nets)?.let { b to it } }.toMap()
                    }
                    delay(1_000)
                }
            } finally { if (isActive) running = false }
        }
    }

    override fun stop() { job?.cancel(); job = null; running = false }

    companion object { const val MAX_SECONDS = RoamLog.MAX_SAMPLES }
}

private fun time(ms: Long) = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(ms))
private fun letter(i: Int) = ('A' + i % 26).toString()

@Composable
fun RoamingScreen(c: RoamingController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_roaming), onBack) {
        PermissionGate(listOf(Manifest.permission.ACCESS_FINE_LOCATION), stringResource(R.string.roam_permission)) {
            if (c.running) OutlinedButton(onClick = c::stop, Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop)) }
            else Button(onClick = c::start, Modifier.fillMaxWidth()) { Text(stringResource(R.string.roam_start)) }
            Text(stringResource(R.string.roam_hint), style = MaterialTheme.typography.bodyMedium)
            val now = c.samples.lastOrNull()
            if (now != null) SectionCard(stringResource(R.string.roam_now)) {
                if (now.bssid == null) Text(stringResource(R.string.roam_not_connected), color = NodusLux.extended.warning)
                else {
                    KeyValue(stringResource(R.string.roam_ap), label(c, now.bssid))
                    now.rssi?.let { r -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.roam_signal)); QualityLabel(QualityScale.wifiRssi(r), "$r dBm")
                    } }
                    now.linkMbps?.let { KeyValue(stringResource(R.string.roam_speed), "$it Mbit/s") }
                    now.frequencyMhz?.let { KeyValue(stringResource(R.string.roam_freq), "$it MHz") }
                }
            }
            if (c.samples.size >= 2) RoamChart(c)
            if (c.samples.isNotEmpty()) SectionCard(stringResource(R.string.roam_events, c.events.size)) {
                if (c.events.isEmpty()) Text(stringResource(R.string.roam_none))
                c.events.forEachIndexed { n, e ->
                    if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val a = c.bssids.indexOf(e.from); val b = c.bssids.indexOf(e.to)
                    Text("${time(e.timeMs)} · ${letter(a)} → ${letter(b)}", fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(R.string.roam_event_rssi, e.rssiBefore?.toString() ?: "-", e.rssiAfter?.toString() ?: "-") + " · " +
                            if (e.gapMs == 0L) stringResource(R.string.roam_seamless) else stringResource(R.string.roam_gap, e.gapMs / 1000.0),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun label(c: RoamingController, bssid: String) = "${c.names[bssid] ?: stringResource(R.string.roam_unknown_ap)} (${RoamNames.tail(bssid)})"

/** RSSI over time; one line style per BSSID, a letter at every change and a legend with the same letters. */
@Composable
private fun RoamChart(c: RoamingController) {
    val scheme = MaterialTheme.colorScheme
    val series = listOf(scheme.primary, scheme.tertiary, NodusLux.extended.warning, scheme.secondary, scheme.outline)
    val axis = scheme.outlineVariant
    val measurer = rememberTextMeasurer()
    val tick = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val mark = MaterialTheme.typography.labelMedium.copy(color = scheme.onSurface, fontWeight = FontWeight.Bold)
    val samples = c.samples
    val desc = stringResource(R.string.roam_chart_desc, samples.size, c.events.size, c.bssids.size)
    SectionCard(stringResource(R.string.roam_chart)) {
        Canvas(Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = desc }) {
            val left = 30.dp.toPx(); val top = 16.dp.toPx(); val bottom = size.height - 4.dp.toPx()
            val t0 = samples.first().timeMs
            val span = maxOf(samples.last().timeMs - t0, 60_000L).toFloat()
            fun x(t: Long) = left + (t - t0) / span * (size.width - left - 4.dp.toPx())
            fun y(r: Int) = bottom - ((r + 100).coerceIn(0, 70) / 70f) * (bottom - top)
            listOf(-90, -70, -50).forEach { v ->
                drawLine(axis, Offset(left, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
                val l = measurer.measure("$v", tick)
                drawText(l, topLeft = Offset(left - l.size.width - 3.dp.toPx(), y(v) - l.size.height / 2f))
            }
            // Line per run of samples on one BSSID; a gap (no connection) leaves the line open.
            var path: Path? = null; var runBssid: String? = null
            fun flush() { path?.let { p -> val i = c.bssids.indexOf(runBssid).coerceAtLeast(0)
                drawPath(p, series[i % series.size], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round,
                    pathEffect = if (i % 2 == 1) PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 5.dp.toPx())) else null)) }; path = null }
            samples.forEach { s ->
                if (s.bssid == null || s.rssi == null) { flush(); runBssid = null; return@forEach }
                if (s.bssid != runBssid) { flush(); runBssid = s.bssid; path = Path().apply { moveTo(x(s.timeMs), y(s.rssi)) } }
                else path?.lineTo(x(s.timeMs), y(s.rssi))
            }
            flush()
            c.events.forEach { e ->
                val px = x(e.timeMs)
                drawLine(scheme.onSurfaceVariant, Offset(px, top), Offset(px, bottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                val l = measurer.measure(letter(c.bssids.indexOf(e.to)), mark)
                drawText(l, topLeft = Offset((px - l.size.width / 2f).coerceIn(left, size.width - l.size.width), 0f))
            }
            samples.firstOrNull { it.bssid != null }?.let { s ->
                val l = measurer.measure(letter(c.bssids.indexOf(s.bssid)), mark)
                drawText(l, topLeft = Offset(x(s.timeMs), 0f))
            }
        }
        c.bssids.forEachIndexed { i, b ->
            val count = samples.count { it.bssid == b }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                Text(letter(i), fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
                Canvas(Modifier.width(28.dp).height(8.dp)) {
                    drawLine(series[i % series.size], Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(),
                        pathEffect = if (i % 2 == 1) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 4.dp.toPx())) else null)
                }
                Text(
                    "${label(c, b)} · ${stringResource(R.string.roam_seconds, count)}", style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Default, modifier = Modifier.padding(end = Spacing.Inner),
                )
            }
        }
    }
}
