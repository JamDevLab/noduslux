package de.jamdevlab.noduslux.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import de.jamdevlab.noduslux.core.SpeedKind
import de.jamdevlab.noduslux.core.SpeedProviders
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.TraceInfo
import java.util.Locale

// Small helpers: the ones in ProScreens are private to that file.

@Composable
private fun RunRow(running: Boolean, label: String, onStart: () -> Unit, onStop: () -> Unit, status: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (running) OutlinedButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        else Button(onClick = onStart) { Text(label) }
        Spacer(Modifier.width(12.dp))
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun netErrorText(code: String): String = when {
    code == "iperf_busy" -> stringResource(R.string.error_iperf_busy)
    code == "iperf_error" -> stringResource(R.string.error_iperf_error)
    code == "iperf_closed" -> stringResource(R.string.error_iperf_closed)
    code == "http_status" -> stringResource(R.string.error_http_status)
    code.contains("timed out", ignoreCase = true) -> stringResource(R.string.error_timeout)
    else -> errorText(code)
}

@Composable
private fun ErrorMessage(code: String?) {
    code?.let { Text(netErrorText(it), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Field(label: String, value: String, maxLines: Int = 2, mono: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value, style = if (mono) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            fontFamily = if (mono) FontFamily.Monospace else null,
        )
    }
}

@Composable
private fun Mono(text: String) = SelectionContainer {
    Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun mbps(v: Double) = stringResource(R.string.net_mbps, String.format(Locale.getDefault(), "%.1f", v))

@Composable
private fun ms(v: Double) = stringResource(R.string.net_ms, String.format(Locale.getDefault(), "%.0f", v))

@Composable
fun WhoisScreen(c: WhoisController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_whois), onBack) {
        HostField(c.query, { c.query = it }, stringResource(R.string.whois_hint)) { c.start() }
        RunRow(c.running, stringResource(R.string.whois_start), c::start, c::stop)
        ErrorMessage(c.error)
        c.result?.let { r ->
            val fields = de.jamdevlab.noduslux.core.WhoisParse.fields(r.text)
            SectionCard(stringResource(R.string.whois_key_data)) {
                if (fields.isEmpty()) Text(stringResource(R.string.whois_no_fields))
                // Name servers share one entry; everything else keeps the order of the answer.
                fields.map { it.first }.distinct().forEach { key ->
                    val label = when (key) {
                        "registrar" -> R.string.whois_registrar
                        "created" -> R.string.whois_created
                        "expires" -> R.string.whois_expires
                        "nameserver" -> R.string.whois_nameserver
                        "netname" -> R.string.whois_netname
                        "org" -> R.string.whois_org
                        "country" -> R.string.whois_country
                        else -> R.string.whois_cidr
                    }
                    Field(stringResource(label), fields.filter { it.first == key }.joinToString("\n") { it.second }, maxLines = 6)
                }
            }
            SectionCard(stringResource(R.string.whois_raw)) {
                Text(stringResource(R.string.whois_server, r.server), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Mono(r.text.trim())
            }
        }
        Hint(stringResource(R.string.whois_note))
    }
}

@Composable
private fun IpCard(title: String, info: TraceInfo) {
    SectionCard(title) {
        Field(stringResource(R.string.pip_address), info.ip ?: "–", mono = true)
        info.loc?.let { code ->
            val name = Locale("", code).displayCountry.ifBlank { code }
            Field(stringResource(R.string.pip_country), if (name == code) code else "$name ($code)")
        }
        info.colo?.let { Field(stringResource(R.string.pip_colo), it) }
        info.warp?.let { Field(stringResource(R.string.pip_warp), it) }
    }
}

@Composable
private fun Unreachable(title: String) {
    SectionCard(title) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(NodusIcons.Offline, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.pip_unreachable, title))
        }
    }
}

@Composable
fun PublicIpScreen(c: PublicIpController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_publicip), onBack) {
        Hint(stringResource(R.string.pip_notice))
        RunRow(c.running, stringResource(R.string.pip_check), c::start, c::stop)
        ErrorMessage(c.error)
        c.v4?.let { IpCard("IPv4", it) }
        c.v6?.let { IpCard("IPv6", it) }
        if (c.done) {
            if (c.v4 == null) Unreachable("IPv4")
            if (c.v6 == null) Unreachable("IPv6")
        }
    }
}

@Composable
fun DnsBenchScreen(c: DnsBenchController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_dnsbench), onBack) {
        RunRow(
            c.running, stringResource(R.string.speed_start), c::start, c::stop,
            if (c.running) stringResource(R.string.dnsb_progress, c.step + 1, c.total) else "",
        )
        ErrorMessage(c.error)
        c.stats.forEach { s ->
            val name = if (s.name == DnsBenchController.SYSTEM) stringResource(R.string.dnsb_system) else s.name
            SectionCard("$name · ${s.address}") {
                val median = s.median
                if (median == null) QualityLabel(Quality.POOR, stringResource(R.string.dnsb_no_answer))
                else {
                    QualityLabel(QualityScale.latencyMs(median), "${stringResource(R.string.dnsb_median)} ${ms(median)}")
                }
                s.uncachedMedian?.let { KeyValue(stringResource(R.string.dnsb_uncached), ms(it)) }
                KeyValue(stringResource(R.string.dnsb_failed), "${s.failures} / ${s.times.size + s.uncached.size + s.failures}")
            }
        }
        Hint(stringResource(R.string.dnsb_hint))
    }
}

@Composable
fun SpeedScreen(c: SpeedController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_speedtest), onBack) {
        SpeedProviderCard(c)
        Hint(stringResource(R.string.speed_notice, c.provider.host))
        RunRow(
            c.running, stringResource(R.string.speed_start), c::start, c::stop,
            when (c.phase) {
                SpeedPhase.LATENCY -> stringResource(R.string.speed_latency_phase)
                SpeedPhase.DOWNLOAD -> stringResource(R.string.speed_download_phase)
                SpeedPhase.UPLOAD -> stringResource(R.string.speed_upload_phase)
                null -> ""
            },
        )
        ErrorMessage(c.error)
        if (c.phase == SpeedPhase.DOWNLOAD || c.phase == SpeedPhase.UPLOAD) {
            Text(mbps(c.live), style = MaterialTheme.typography.displaySmall)
        }
        if (c.latency != null || c.down != null || c.up != null) {
            SectionCard(stringResource(R.string.iperf_result)) {
                c.down?.let { KeyValue(stringResource(R.string.speed_download), mbps(it)) }
                c.up?.let { KeyValue(stringResource(R.string.speed_upload), mbps(it)) }
                if (!c.provider.hasUpload && c.down != null) KeyValue(stringResource(R.string.speed_upload), stringResource(R.string.speed_no_upload))
                c.latency?.let { l ->
                    QualityLabel(QualityScale.latencyMs(l.medianMs), "${stringResource(R.string.speed_latency)} ${ms(l.medianMs)}")
                    l.jitterMs?.let { KeyValue(stringResource(R.string.speed_jitter), ms(it)) }
                }
            }
        }
    }
}

/** Current provider with its host (the third party), and a radio list to change it. */
@Composable
private fun SpeedProviderCard(c: SpeedController) {
    SectionCard(stringResource(R.string.speed_provider)) {
        val p = c.provider
        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !c.running) { c.choosing = !c.choosing }) {
            Text(p.name, style = MaterialTheme.typography.titleMedium)
            Text(
                "${p.host} · " + stringResource(if (p.hasUpload) R.string.speed_both else R.string.speed_down_only),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!c.running) TextButton(onClick = { c.choosing = !c.choosing }) {
            Text(stringResource(if (c.choosing) R.string.speed_close else R.string.speed_change))
        }
        if (c.choosing) {
            listOf(
                SpeedKind.CLOUDFLARE to R.string.speed_group_cloudflare,
                SpeedKind.LIBRESPEED to R.string.speed_group_librespeed,
                SpeedKind.FILE to R.string.speed_group_files,
            ).forEach { (kind, title) ->
                Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                SpeedProviders.ALL.filter { it.kind == kind }.forEach { o ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = o == p, role = Role.RadioButton, onClick = { c.select(o) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = o == p, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(o.name, style = MaterialTheme.typography.bodyLarge)
                            Text(o.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IperfScreen(c: IperfController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_iperf), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.iperf_host)) { c.start() }
        OutlinedTextField(
            value = c.port, onValueChange = { c.port = it.filter(Char::isDigit).take(5) }, singleLine = true,
            label = { Text(stringResource(R.string.iperf_port)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        val modes = listOf(IperfMode.UPLOAD to R.string.iperf_upload, IperfMode.DOWNLOAD to R.string.iperf_download, IperfMode.SINK to R.string.iperf_sink)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { i, (m, label) ->
                SegmentedButton(selected = c.mode == m, onClick = { c.select(m) }, shape = SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(stringResource(label)) }
            }
        }
        RunRow(c.running, stringResource(R.string.iperf_start), c::start, c::stop, if (c.running) stringResource(R.string.iperf_running) else "")
        ErrorMessage(c.error)
        c.result?.let { r ->
            SectionCard(stringResource(R.string.iperf_result)) { Text(mbps(r), style = MaterialTheme.typography.displaySmall) }
        }
        if (c.samples.isNotEmpty()) {
            SectionCard(stringResource(R.string.iperf_per_second)) {
                c.samples.forEachIndexed { i, v -> KeyValue(stringResource(R.string.iperf_second, i + 1), mbps(v)) }
            }
        }
        Hint(stringResource(R.string.iperf_hint))
    }
}
