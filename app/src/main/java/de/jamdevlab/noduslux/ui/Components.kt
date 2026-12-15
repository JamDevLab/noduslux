package de.jamdevlab.noduslux.ui

import androidx.compose.material3.SegmentedButton
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing

@StringRes
fun ToolId.title(): Int = when (this) {
    ToolId.PING -> R.string.tool_ping
    ToolId.SCAN -> R.string.tool_scan
    ToolId.PORTS -> R.string.tool_ports
    ToolId.DNS -> R.string.tool_dns
    ToolId.WOL -> R.string.tool_wol
    ToolId.IPCALC -> R.string.tool_ipcalc
    ToolId.WIFI -> R.string.tool_wifi
    ToolId.BLE -> R.string.tool_ble
    ToolId.CELL -> R.string.tool_cell
    ToolId.VPN -> R.string.tool_vpn
    ToolId.TRACE -> R.string.tool_trace
    ToolId.MTU -> R.string.tool_mtu
    ToolId.TLS -> R.string.tool_tls
    ToolId.HTTP -> R.string.tool_http
    ToolId.MDNS -> R.string.tool_mdns
    ToolId.SSDP -> R.string.tool_ssdp
    ToolId.TCP -> R.string.tool_tcp
    ToolId.MODULE -> R.string.tool_module
    ToolId.WHOIS -> R.string.tool_whois
    ToolId.PUBLIC_IP -> R.string.tool_publicip
    ToolId.DNSBENCH -> R.string.tool_dnsbench
    ToolId.SPEEDTEST -> R.string.tool_speedtest
    ToolId.IPERF -> R.string.tool_iperf
    ToolId.MQTT -> R.string.tool_mqtt
    ToolId.SNMP -> R.string.tool_snmp
    ToolId.FRITZ -> R.string.tool_fritz
    ToolId.IGD -> R.string.tool_igd
    ToolId.IPV6 -> R.string.tool_ipv6
    ToolId.CAPTIVE -> R.string.tool_captive
    ToolId.DNSLEAK -> R.string.tool_dnsleak
    ToolId.NTP -> R.string.tool_ntp
    ToolId.ROAMING -> R.string.tool_roaming
    ToolId.GATT -> R.string.tool_gatt
    ToolId.BEACON -> R.string.tool_beacon
    ToolId.TRACKER -> R.string.tool_tracker
}

/** Short label for the home tiles (four per row). */
@StringRes
fun ToolId.shortTitle(): Int = when (this) {
    ToolId.WOL -> R.string.tile_wol
    ToolId.IPCALC -> R.string.tile_ipcalc
    ToolId.CELL -> R.string.tile_cell
    ToolId.TRACE -> R.string.tile_trace
    ToolId.MTU -> R.string.tile_mtu
    ToolId.TLS -> R.string.tile_tls
    ToolId.HTTP -> R.string.tile_http
    ToolId.MDNS -> R.string.tile_mdns
    ToolId.SSDP -> R.string.tile_ssdp
    ToolId.TCP -> R.string.tile_tcp
    ToolId.MODULE -> R.string.tile_module
    ToolId.DNSBENCH -> R.string.tile_dnsbench
    ToolId.MQTT -> R.string.tile_mqtt
    ToolId.SNMP -> R.string.tile_snmp
    ToolId.FRITZ -> R.string.tile_fritz
    ToolId.IGD -> R.string.tile_igd
    else -> title()
}

@StringRes
fun ToolId.summary(): Int = when (this) {
    ToolId.PING -> R.string.tool_ping_summary
    ToolId.SCAN -> R.string.tool_scan_summary
    ToolId.PORTS -> R.string.tool_ports_summary
    ToolId.DNS -> R.string.tool_dns_summary
    ToolId.WOL -> R.string.tool_wol_summary
    ToolId.IPCALC -> R.string.tool_ipcalc_summary
    ToolId.WIFI -> R.string.tool_wifi_summary
    ToolId.BLE -> R.string.tool_ble_summary
    ToolId.CELL -> R.string.tool_cell_summary
    ToolId.VPN -> R.string.tool_vpn_summary
    ToolId.TRACE -> R.string.tool_trace_summary
    ToolId.MTU -> R.string.tool_mtu_summary
    ToolId.TLS -> R.string.tool_tls_summary
    ToolId.HTTP -> R.string.tool_http_summary
    ToolId.MDNS -> R.string.tool_mdns_summary
    ToolId.SSDP -> R.string.tool_ssdp_summary
    ToolId.TCP -> R.string.tool_tcp_summary
    ToolId.MODULE -> R.string.tool_module_summary
    ToolId.WHOIS -> R.string.tool_whois_summary
    ToolId.PUBLIC_IP -> R.string.tool_publicip_summary
    ToolId.DNSBENCH -> R.string.tool_dnsbench_summary
    ToolId.SPEEDTEST -> R.string.tool_speedtest_summary
    ToolId.IPERF -> R.string.tool_iperf_summary
    ToolId.MQTT -> R.string.tool_mqtt_summary
    ToolId.SNMP -> R.string.tool_snmp_summary
    ToolId.FRITZ -> R.string.tool_fritz_summary
    ToolId.IGD -> R.string.tool_igd_summary
    ToolId.IPV6 -> R.string.tool_ipv6_summary
    ToolId.CAPTIVE -> R.string.tool_captive_summary
    ToolId.DNSLEAK -> R.string.tool_dnsleak_summary
    ToolId.NTP -> R.string.tool_ntp_summary
    ToolId.ROAMING -> R.string.tool_roaming_summary
    ToolId.GATT -> R.string.tool_gatt
    ToolId.BEACON -> R.string.tool_beacon
    ToolId.TRACKER -> R.string.tool_tracker
}

/** Screen frame with back arrow and scrollable content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScaffold(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: (@Composable () -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    // Tab roots (bottom bar) have no back arrow.
                    if (onBack != null) IconButton(onClick = onBack) { Icon(NodusIcons.Back, stringResource(R.string.back)) }
                },
                actions = actions,
            )
        },
        floatingActionButton = { floatingActionButton?.invoke() },
    ) { padding ->
        PullRefresh(onRefresh, Modifier.padding(padding)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.Edge),
                verticalArrangement = Arrangement.spacedBy(Spacing.Gap),
            ) {
                content()
                // Room so the last row can scroll above an extended FAB (56 dp + margin).
                Spacer(Modifier.size(if (floatingActionButton != null) Spacing.Edge * 6 else Spacing.Edge))
            }
        }
    }
}

/** Pull to refresh as a pure user action; the indicator only confirms the pull briefly, the screen shows the real progress. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullRefresh(onRefresh: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (onRefresh == null) return Box(modifier) { content() }
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled) { if (pulled) { delay(700); pulled = false } }
    PullToRefreshBox(pulled, { pulled = true; onRefresh() }, modifier) { content() }
}

@Composable
fun qualityWord(q: Quality) = stringResource(
    when (q) {
        Quality.GOOD -> R.string.quality_good
        Quality.FAIR -> R.string.quality_fair
        Quality.POOR -> R.string.quality_poor
        Quality.UNKNOWN -> R.string.quality_unknown
    },
)

fun qualityIcon(q: Quality) = when (q) {
    Quality.GOOD -> NodusIcons.Check
    Quality.FAIR -> NodusIcons.Warning
    Quality.POOR -> NodusIcons.Error
    Quality.UNKNOWN -> NodusIcons.Offline
}

/** Color plus icon plus word: status is never shown by color alone. */
@Composable
fun QualityLabel(quality: Quality, text: String, compact: Boolean = false) {
    val (color, icon) = when (quality) {
        Quality.GOOD -> MaterialTheme.colorScheme.primary to NodusIcons.Check
        Quality.FAIR -> NodusLux.extended.warning to NodusIcons.Warning
        Quality.POOR -> MaterialTheme.colorScheme.error to NodusIcons.Error
        Quality.UNKNOWN -> MaterialTheme.colorScheme.outline to NodusIcons.Offline
    }
    val word = stringResource(
        when (quality) {
            Quality.GOOD -> R.string.quality_good
            Quality.FAIR -> R.string.quality_fair
            Quality.POOR -> R.string.quality_poor
            Quality.UNKNOWN -> R.string.quality_unknown
        },
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(if (compact) 14.dp else 18.dp))
        // Compact: the icon carries the rating visually, the word stays for screen readers.
        Text(
            if (compact) text else "$text · $word",
            color = color,
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            maxLines = 1,
            modifier = if (compact) Modifier.semantics { contentDescription = "$text, $word" } else Modifier,
        )
    }
}

/** Translates the short error codes of the controllers. */
@Composable
fun errorText(code: String): String = when (code) {
    "invalid_host" -> stringResource(R.string.error_invalid_host)
    "unknown_host" -> stringResource(R.string.error_unknown_host)
    "invalid_ports" -> stringResource(R.string.error_invalid_ports)
    "invalid_mac" -> stringResource(R.string.error_invalid_mac)
    "invalid_port" -> stringResource(R.string.error_invalid_port)
    "invalid_broadcast" -> stringResource(R.string.error_invalid_broadcast)
    "invalid_url" -> stringResource(R.string.error_invalid_url)
    "no_network" -> stringResource(R.string.error_no_network)
    "save_failed" -> stringResource(R.string.error_save_failed)
    else -> code
}

@Composable
fun KeyValue(key: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = valueColor)
    }
}

