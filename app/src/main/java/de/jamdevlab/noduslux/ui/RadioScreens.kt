package de.jamdevlab.noduslux.ui

import androidx.compose.ui.semantics.heading
import de.jamdevlab.noduslux.core.Ble
import de.jamdevlab.noduslux.core.BeaconKind
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedCard
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.ApGroups
import de.jamdevlab.noduslux.core.Band
import de.jamdevlab.noduslux.core.RoamingSupport
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.Security
import de.jamdevlab.noduslux.core.Tunnel
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.core.WifiAnalysis
import de.jamdevlab.noduslux.core.WifiNet
import de.jamdevlab.noduslux.core.frequencyOfChannel
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * Shows [content] once all [permissions] are granted; otherwise explains why and asks.
 * After a "don't ask again" denial the button opens the app settings instead.
 */
@Composable
fun PermissionGate(permissions: List<String>, rationale: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var asked by remember { mutableIntStateOf(0) }
    val granted = remember(tick) { permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++; asked++ }
    if (granted) { content(); return }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
            Text(rationale, style = MaterialTheme.typography.bodyMedium)
            if (asked == 0) {
                Button(onClick = { launcher.launch(permissions.toTypedArray()) }) { Text(stringResource(R.string.permission_allow)) }
            } else {
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }) { Text(stringResource(R.string.permission_settings)) }
                Button(onClick = { launcher.launch(permissions.toTypedArray()) }) { Text(stringResource(R.string.permission_allow)) }
            }
        }
    }
}

private fun time(ms: Long?) = ms?.let { DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it)) } ?: "–"

// ---------------------------------------------------------------- Wi-Fi

@Composable
fun WifiScreen(c: WifiController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_wifi), onBack, actions = {
        IconButton(onClick = c::refresh) { Icon(NodusIcons.Refresh, stringResource(R.string.refresh)) }
    }, onRefresh = c::refresh) {
        PermissionGate(listOf(Manifest.permission.ACCESS_FINE_LOCATION), stringResource(R.string.wifi_permission)) {
            LaunchedEffect(Unit) { c.start() }
            WifiHints(c)
            val views = listOf(false to R.string.wifi_view_list, true to R.string.wifi_view_channels)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                views.forEachIndexed { i, (analyzer, label) ->
                    SegmentedButton(c.analyzer == analyzer, { c.analyzer = analyzer }, SegmentedButtonDefaults.itemShape(i, views.size)) { Text(stringResource(label)) }
                }
            }
            if (c.analyzer) ChannelAnalyzer(c) else WifiList(c)
        }
    }
}

/** Why the list may be empty (location or Wi-Fi off) and how old the data is; texts, not only colors. */
@Composable
private fun WifiHints(c: WifiController) {
    val context = LocalContext.current
    if (!c.locationOn) {
        Text(stringResource(R.string.wifi_location_off), color = NodusLux.extended.warning)
        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.wifi_location_settings))
        }
    }
    if (!c.wifiOn) Text(stringResource(R.string.wifi_off), color = NodusLux.extended.warning)
    else if (c.locationOn && c.nets.isEmpty() && c.updated != null) Text(stringResource(R.string.wifi_no_results), style = MaterialTheme.typography.bodyMedium)
    val ageS = c.nets.minOfOrNull { it.ageMs }?.div(1000)
    if (ageS != null && ageS > 20) Text(
        if (ageS < 120) stringResource(R.string.wifi_age_s, ageS.toInt()) else stringResource(R.string.wifi_age_min, (ageS / 60).toInt()),
        style = MaterialTheme.typography.bodySmall, color = NodusLux.extended.warning,
    )
}

@Composable
private fun WifiList(c: WifiController) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = c.band == null, onClick = { c.band = null }, label = { Text(stringResource(R.string.wifi_all)) })
        Band.entries.forEach { b ->
            FilterChip(selected = c.band == b, onClick = { c.band = b }, label = { Text(b.label, maxLines = 1) })
        }
    }
    val shown = c.nets.filter { c.band == null || it.band == c.band }
    Text(stringResource(R.string.wifi_count, shown.size, time(c.updated)), style = MaterialTheme.typography.bodySmall)
    Recommendation(c.nets, c.ownBssid)
    val mesh = ApGroups.meshNodes(c.nets)
    shown.forEach { n -> WifiRow(n, n.bssid == c.ownBssid, mesh[n.ssid]) }
    Text(stringResource(R.string.wifi_throttle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Recommendation(nets: List<WifiNet>, own: String?) {
    val ownNet = nets.firstOrNull { it.bssid == own } ?: return
    val band = ownNet.band ?: return
    val best = WifiAnalysis.recommend(band, nets, own) ?: return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(Spacing.Card)) {
            Text(stringResource(R.string.wifi_recommend_title, band.label), style = MaterialTheme.typography.labelLarge)
            Text(
                if (best == ownNet.channel) stringResource(R.string.wifi_recommend_keep, best)
                else stringResource(R.string.wifi_recommend_change, ownNet.channel ?: 0, best),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun WifiRow(n: WifiNet, own: Boolean, meshNodes: Int?) {
    val weak = n.security == Security.OPEN || n.security == Security.WEP
    // Two lines instead of the three-line ListItem: name + rating, then facts and security.
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (n.ssid ?: stringResource(R.string.wifi_hidden)) + if (own) " · " + stringResource(R.string.wifi_connected) else "",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (own) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            QualityLabel(QualityScale.wifiRssi(n.rssi), "${n.rssi}", compact = true)
        }
        Text(
            listOfNotNull(
                n.band?.label,
                n.channel?.let { stringResource(R.string.net_channel, it) },
                "${n.widthMhz} MHz",
                vendorOf(n.bssid),
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            n.security.label + if (weak) " · " + stringResource(R.string.wifi_insecure) else "",
            style = MaterialTheme.typography.bodyMedium,
            color = if (n.security == Security.WEP) MaterialTheme.colorScheme.error else if (weak) NodusLux.extended.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        n.roaming?.let { RoamingChips(it) }
        if (meshNodes != null) Text(stringResource(R.string.wifi_mesh_nodes, meshNodes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}

/** 802.11k/v/r as chips; a supported one carries a check mark, the others are listed in words, so color is never the signal. */
@Composable
private fun RoamingChips(r: RoamingSupport) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("k" to r.k, "v" to r.v, "r" to r.r).filter { it.second }.forEach { (name, _) ->
            AssistChip(
                onClick = {}, label = { Text(name) },
                leadingIcon = { Icon(NodusIcons.Check, null, Modifier.size(16.dp)) },
                modifier = Modifier.semantics { contentDescription = "802.11$name" },
            )
        }
        Text(
            if (r.any) stringResource(R.string.wifi_roaming_some, listOf("k" to r.k, "v" to r.v, "r" to r.r).filter { !it.second }.joinToString("/") { it.first }.ifEmpty { "-" })
            else stringResource(R.string.wifi_roaming_none),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- Mobile network

@Composable
fun CellScreen(c: CellController, operator: String?, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_cell), onBack, actions = {
        IconButton(onClick = c::refresh) { Icon(NodusIcons.Refresh, stringResource(R.string.refresh)) }
    }) {
        PermissionGate(listOf(Manifest.permission.ACCESS_FINE_LOCATION), stringResource(R.string.cell_permission)) {
            LaunchedEffect(Unit) { c.refresh() }
            val serving = c.readings.firstOrNull { it.registered }
            val neighbours = c.readings.filter { !it.registered }
            if (serving == null) Text(stringResource(R.string.cell_none))
            serving?.let { r ->
                val lte = r.tech == "LTE" || r.tech == "5G NR"
                val onHero = NodusLux.extended.onHeroContainer
                Card(
                    colors = CardDefaults.cardColors(containerColor = NodusLux.extended.heroContainer, contentColor = onHero),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(Spacing.Card), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(operator ?: r.operator ?: stringResource(R.string.tool_cell), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.tech, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            if (r.bands.isNotEmpty()) Text(bandText(r), style = MaterialTheme.typography.bodySmall)
                        }
                        r.rsrpOrRssi?.let { v ->
                            Column(horizontalAlignment = Alignment.End) {
                                Text("$v", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Text(if (lte) "dBm RSRP" else "dBm", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (lte) SectionCard(stringResource(R.string.cell_quality)) {
                    SignalRow("RSRP", r.rsrpOrRssi, "dBm", QualityScale.cellRsrp(r.rsrpOrRssi), -140, -44)
                    SignalRow("RSRQ", r.rsrq, "dB", QualityScale.cellRsrq(r.rsrq), -20, -3)
                    SignalRow("SINR", r.sinr, "dB", QualityScale.cellSinr(r.sinr), -10, 30)
                }
                SectionCard(stringResource(R.string.cell_cell)) {
                    r.pci?.let { KeyValue("PCI", "$it") }
                    r.channel?.let { KeyValue(if (r.tech == "5G NR") "NR-ARFCN" else if (r.tech == "LTE") "EARFCN" else "ARFCN", "$it" + (r.bands.firstOrNull()?.let { b -> " (${stringResource(R.string.cell_band, "$b")})" } ?: "")) }
                    r.area?.let { KeyValue(if (lte) "TAC" else "LAC", "$it") }
                    r.cellId?.let { KeyValue(stringResource(R.string.cell_id), "$it") }
                }
            }
            if (neighbours.isNotEmpty()) SectionCard(stringResource(R.string.cell_neighbours)) {
                neighbours.forEach { n ->
                    KeyValue(
                        listOfNotNull(n.pci?.let { "PCI $it" }, n.bands.firstOrNull()?.let { b -> if (n.tech == "5G NR") "n$b" else stringResource(R.string.cell_band, "$b") } ?: n.tech).joinToString(" · "),
                        n.rsrpOrRssi?.let { "$it dBm" } ?: "–",
                    )
                }
            }
            Text(stringResource(R.string.cell_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun bandText(r: de.jamdevlab.noduslux.net.CellReading): String {
    val band = stringResource(R.string.cell_band, "")
    return r.tech.removePrefix("5G ") + " " + r.bands.joinToString("/") { if (r.tech == "5G NR") "n$it" else "$band$it" }
}

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    OutlinedCard(
        shape = RoundedCornerShape(Spacing.Corner),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

/** Value, rating word and a bar from [min] to [max]; the bar color follows the rating, the word says it too. */
@Composable
private fun SignalRow(name: String, value: Int?, unit: String, q: de.jamdevlab.noduslux.core.Quality, min: Int, max: Int) {
    if (value == null) return
    val color = when (q) {
        de.jamdevlab.noduslux.core.Quality.GOOD -> MaterialTheme.colorScheme.primary
        de.jamdevlab.noduslux.core.Quality.FAIR -> NodusLux.extended.warning
        de.jamdevlab.noduslux.core.Quality.POOR -> MaterialTheme.colorScheme.error
        de.jamdevlab.noduslux.core.Quality.UNKNOWN -> MaterialTheme.colorScheme.outline
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("$value $unit · ${qualityWord(q)}", style = MaterialTheme.typography.bodyMedium)
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = { ((value - min).toFloat() / (max - min)).coerceIn(0f, 1f) },
            color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------- VPN

@Composable
fun VpnScreen(c: VpnController, ssid: String?, onBack: () -> Unit) {
    LaunchedEffect(Unit) { c.refresh() }
    ToolScaffold(stringResource(R.string.tool_vpn), onBack) {
        val s = c.status ?: return@ToolScaffold
        val onHero = NodusLux.extended.onHeroContainer
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (s.active) NodusLux.extended.heroContainer else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (s.active) onHero else MaterialTheme.colorScheme.onSurface,
            ),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(NodusIcons.Lock, null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(stringResource(if (s.active) R.string.vpn_active else R.string.vpn_inactive), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (s.active) Text(
                            listOfNotNull(
                                s.underlying?.let { u -> stringResource(R.string.vpn_over, transportName(u) + if (u == "WIFI" && ssid != null) " „$ssid“" else "") },
                                s.interfaceName?.let { stringResource(R.string.vpn_interface, it) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (s.active) {
                    HeroValue(stringResource(R.string.vpn_tunnel_ip), s.addresses.joinToString("\n") { it.substringBefore('/') }.ifEmpty { "–" })
                    HeroValue(stringResource(R.string.vpn_dns), s.dns.joinToString("\n").ifEmpty { "–" })
                    val kind = s.routing?.ipv4?.let { stringResource(if (it == Tunnel.FULL) R.string.vpn_full else R.string.vpn_split) }
                    HeroValue(stringResource(R.string.vpn_routes), (s.routes.firstOrNull { it == "0.0.0.0/0" } ?: s.routes.firstOrNull() ?: "–") + (kind?.let { " · $it" } ?: ""))
                }
            }
        }
        if (!s.active) {
            Text(stringResource(R.string.vpn_none_hint), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = c::refresh) { Text(stringResource(R.string.refresh)) }
            return@ToolScaffold
        }
        val routing = s.routing
        SectionCard(stringResource(R.string.vpn_leak_title)) {
            if (routing != null) {
                CheckLine(routing.ipv4 == Tunnel.FULL, stringResource(if (routing.ipv4 == Tunnel.FULL) R.string.vpn_v4_full else R.string.vpn_v4_split), warnOnly = true)
                CheckLine(s.dns.isNotEmpty(), stringResource(if (s.dns.isNotEmpty()) R.string.vpn_dns_ok else R.string.vpn_dns_leak), warnOnly = false)
                if (s.ipv6Leak) CheckLine(false, stringResource(R.string.vpn_v6_leak) + (s.leakedIpv6?.let { "\n" + stringResource(R.string.vpn_v6_visible, it) } ?: ""), warnOnly = false)
                else CheckLine(true, stringResource(if (routing.ipv6 == Tunnel.FULL) R.string.vpn_v6_full else R.string.vpn_v6_no_v6), warnOnly = true)
            }
            OutlinedButton(onClick = c::refresh) { Text(stringResource(R.string.vpn_retest)) }
        }
        SectionCard(stringResource(R.string.vpn_target_title)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = c.target, onValueChange = { c.target = it }, singleLine = true,
                    placeholder = { Text("192.168.178.1") }, modifier = Modifier.weight(1f),
                )
                Button(onClick = c::check) { Text(stringResource(R.string.vpn_check)) }
            }
            c.targetResult?.let { r ->
                Text(
                    when {
                        r == "invalid" -> stringResource(R.string.error_unknown_host)
                        r.startsWith("route:") -> stringResource(R.string.vpn_target_yes, r.removePrefix("route:"))
                        else -> stringResource(R.string.vpn_target_no, transportName(s.underlying ?: "WIFI"))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(stringResource(R.string.vpn_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HeroValue(key: String, value: String) {
    Row {
        Text(key, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun transportName(t: String) = stringResource(
    when (t) {
        "WIFI" -> R.string.net_wifi
        "CELLULAR" -> R.string.net_cellular
        else -> R.string.net_ethernet
    },
)

@Composable
private fun CheckLine(ok: Boolean, text: String, warnOnly: Boolean) {
    val color = when {
        ok -> MaterialTheme.colorScheme.primary
        warnOnly -> NodusLux.extended.warning
        else -> MaterialTheme.colorScheme.error
    }
    Row {
        Icon(if (ok) NodusIcons.Check else NodusIcons.Warning, null, tint = color)
        Text(text, color = color, modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
