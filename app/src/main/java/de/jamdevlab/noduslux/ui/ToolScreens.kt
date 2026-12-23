package de.jamdevlab.noduslux.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.Spacer
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import de.jamdevlab.noduslux.core.DeviceList
import de.jamdevlab.noduslux.core.DeviceSort
import de.jamdevlab.noduslux.core.DeviceType
import de.jamdevlab.noduslux.core.DeviceView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Ipv4
import de.jamdevlab.noduslux.core.Ports
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.Subnet
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.net.NetworkSnapshot
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private fun fmt(ms: Double?) = ms?.let { String.format(Locale.getDefault(), "%.1f ms", it) } ?: "–"

@Composable
internal fun HostField(value: String, onChange: (String) -> Unit, label: String, onGo: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StartStop(running: Boolean, onStart: () -> Unit, onStop: () -> Unit, startLabel: String) {
    if (running) OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop)) }
    else Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text(startLabel) }
}

@Composable
private fun ErrorLine(code: String?) {
    code?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error) }
}

@Composable
fun PingScreen(c: PingController, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val s = c.stats
    val shareText = stringResource(R.string.ping_share_text, c.host, fmt(s.minMs), fmt(s.avgMs), fmt(s.maxMs), String.format(Locale.getDefault(), "%.0f %%", s.lossPercent), s.received, s.sent)
    ToolScaffold(stringResource(R.string.tool_ping), onBack, actions = {
        if (s.received > 0) IconButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, shareText)
            context.startActivity(android.content.Intent.createChooser(send, null))
        }) { Icon(NodusIcons.Share, stringResource(R.string.share)) }
    }) {
        // Target and start/stop in one row, as in the draft.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { HostField(c.host, { c.host = it }, stringResource(R.string.ping_target)) { c.start() } }
            if (c.running) Button(
                onClick = c::stop,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.stop)) }
            else Button(onClick = c::start, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) { Text(stringResource(R.string.start)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(10, 50, 0).forEach { n ->
                FilterChip(
                    selected = c.count == n, onClick = { c.count = n }, enabled = !c.running,
                    label = { Text(if (n == 0) stringResource(R.string.ping_endless) else stringResource(R.string.ping_count, n)) },
                )
            }
        }
        ErrorLine(c.error)
        if (s.sent > 0 || s.received > 0) {
            OutlinedCard(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row {
                        Stat(stringResource(R.string.ping_min), fmtShort(s.minMs), Modifier.weight(1f))
                        Stat(stringResource(R.string.ping_avg_short), fmtShort(s.avgMs), Modifier.weight(1f), MaterialTheme.colorScheme.primary)
                        Stat(stringResource(R.string.ping_max), fmtShort(s.maxMs), Modifier.weight(1f))
                        Stat(stringResource(R.string.ping_loss_short), String.format(Locale.getDefault(), "%.0f %%", s.lossPercent), Modifier.weight(1f))
                    }
                    // Rating as icon + word next to the numbers: status never by color alone.
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        QualityLabel(QualityScale.latencyMs(s.avgMs), stringResource(R.string.ping_latency), compact = false)
                        QualityLabel(QualityScale.packetLossPercent(if (s.sent == 0) null else s.lossPercent), stringResource(R.string.ping_loss_short))
                    }
                    LatencyChart(s.replies.map { it.timeMs })
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(stringResource(R.string.ping_replies).uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).semantics { heading() })
                c.resolved?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (s.replies.isNotEmpty()) OutlinedCard(
                shape = RoundedCornerShape(Spacing.Corner),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    s.replies.takeLast(20).asReversed().forEach { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text("seq=${r.seq}" + (r.ttl?.let { " ttl=$it" } ?: ""), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(fmt(r.timeMs), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

private fun fmtShort(ms: Double?) = ms?.let { if (it >= 10) String.format(Locale.getDefault(), "%.0f", it) else String.format(Locale.getDefault(), "%.1f", it) } ?: "–"

/** Line chart of the last 30 round-trip times with a filled area; the numbers above are the accessible version. */
@Composable
private fun LatencyChart(values: List<Double>) {
    if (values.isEmpty()) return
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val shown = values.takeLast(30)
    val desc = stringResource(R.string.ping_chart_desc, shown.size)
    Column {
        Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = desc }) {
            val max = (shown.maxOrNull() ?: 1.0).coerceAtLeast(1.0) * 1.15
            listOf(0.25f, 0.5f, 0.75f).forEach { f -> drawLine(grid, Offset(0f, size.height * f), Offset(size.width, size.height * f), 1.dp.toPx()) }
            val step = size.width / 29f
            // Right-aligned: the newest reply is always at "now".
            val x0 = size.width - (shown.size - 1) * step
            fun pt(i: Int) = Offset(x0 + i * step, (size.height - shown[i] / max * size.height).toFloat())
            val path = Path().apply { moveTo(pt(0).x, pt(0).y); for (i in 1 until shown.size) lineTo(pt(i).x, pt(i).y) }
            val area = Path().apply { addPath(path); lineTo(pt(shown.lastIndex).x, size.height); lineTo(x0, size.height); close() }
            drawPath(area, line.copy(alpha = 0.15f))
            drawPath(path, line, style = Stroke(2.dp.toPx()))
            if (shown.size == 1) drawCircle(line, 3.dp.toPx(), pt(0))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.ping_ago, 30), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.ping_now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(c: ScanController, net: NetworkSnapshot, open: (Screen) -> Unit, onBack: (() -> Unit)?) {
    LaunchedEffect(net.profileKey) { c.load(net) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sort by rememberSaveable { mutableStateOf(DeviceSort.IP) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    ToolScaffold(
        stringResource(R.string.tool_scan), onBack,
        onRefresh = { if (!c.running) c.start(net) },
        floatingActionButton = {
            // Scanning only ever starts from this button: nothing runs on its own.
            if (c.running) ExtendedFloatingActionButton(
                onClick = c::stop,
                icon = { Icon(NodusIcons.Close, null) },
                text = { Text(stringResource(R.string.stop)) },
            ) else ExtendedFloatingActionButton(
                onClick = { c.start(net) },
                icon = { Icon(NodusIcons.Refresh, null) },
                text = { Text(stringResource(R.string.scan_start)) },
            )
        },
    ) {
        val online = c.devices.filter { it.online }
        val offline = c.devices.filter { !it.online }
        val new = c.devices.count { it.isNew }
        // Profile line from the draft: which stored device list this network uses, with the search toggle.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(stringResource(R.string.scan_profile_name, net.ssid ?: stringResource(R.string.net_none)), net.subnet?.toString()).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (c.devices.isNotEmpty()) IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(if (searching) NodusIcons.Close else NodusIcons.Search, stringResource(if (searching) R.string.lan_search_close else R.string.lan_search_open))
            }
        }
        if (searching && c.devices.isNotEmpty()) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.lan_search_hint)) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        c.progress?.let { (done, total) ->
            LinearProgressIndicator(progress = { if (total == 0) 0f else done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.scan_running, done, total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (c.resolving) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.lan_resolving), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Counts and last scan share one line.
        val last = if (c.progress == null) c.lastScan?.let { stringResource(R.string.scan_last, ago(it)) } else null
        val counts = if (c.devices.isNotEmpty()) stringResource(R.string.lan_summary, online.size, c.devices.size) else null
        listOfNotNull(counts, last).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { heading() })
        }
        ErrorLine(c.error)
        val labels = DeviceType.entries.associateWith { it.label() }
        val typeOf = { d: DeviceView -> DeviceList.typeOf(d.device, net.gateway, net.ipv4) }
        if (c.devices.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
                listOf(
                    "all" to stringResource(R.string.filter_all, c.devices.size),
                    "online" to stringResource(R.string.filter_online, online.size),
                    "new" to stringResource(R.string.filter_new, new),
                    "offline" to stringResource(R.string.filter_offline, offline.size),
                ).forEach { (key, label) -> FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(label, maxLines = 1) }) }
            }
            var sortOpen by remember { mutableStateOf(false) }
            val sorts = listOf(
                DeviceSort.IP to R.string.lan_sort_ip, DeviceSort.NAME to R.string.lan_sort_name,
                DeviceSort.TYPE to R.string.lan_sort_type, DeviceSort.SEEN to R.string.lan_sort_seen,
            )
            Box {
                IconButton(onClick = { sortOpen = true }) {
                    Icon(NodusIcons.Sort, stringResource(R.string.lan_sort_label) + ": " + stringResource(sorts.first { it.first == sort }.second))
                }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    sorts.forEach { (key, label) ->
                        // The check mark and the selected state carry the choice, not color.
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            leadingIcon = { if (sort == key) Icon(NodusIcons.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = { sort = key; sortOpen = false },
                            modifier = Modifier.semantics { selected = sort == key },
                        )
                    }
                }
            }
        }
        fun shown(list: List<DeviceView>) = DeviceList.sort(list, sort, typeOf).filter { DeviceList.matches(it, query, labels.getValue(typeOf(it))) }
        val shownOnline = shown(when (filter) { "offline" -> emptyList(); "new" -> online.filter { it.isNew }; else -> online })
        val shownOffline = shown(if (filter == "all" || filter == "offline") offline else emptyList())
        if (c.devices.isNotEmpty() && shownOnline.isEmpty() && shownOffline.isEmpty()) Text(stringResource(R.string.lan_no_match), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (shownOnline.isNotEmpty()) DeviceCard {
            shownOnline.forEachIndexed { i, d ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DeviceRow(d, net, typeOf(d)) { open(Screen.Device(d.device.ip)) }
            }
        }
        if (shownOffline.isNotEmpty()) {
            Text(stringResource(R.string.scan_offline_title).uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
            DeviceCard {
                shownOffline.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DeviceRow(d, net, typeOf(d)) { open(Screen.Device(d.device.ip)) }
                }
            }
        }
        Text(stringResource(R.string.scan_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        var confirmForget by rememberSaveable { mutableStateOf(false) }
        if (c.devices.isNotEmpty() && !c.running) {
            TextButton(onClick = { confirmForget = true }) { Text(stringResource(R.string.scan_forget)) }
        }
        if (confirmForget) {
            AlertDialog(
                onDismissRequest = { confirmForget = false },
                title = { Text(stringResource(R.string.scan_forget)) },
                text = { Text(stringResource(R.string.scan_forget_confirm)) },
                confirmButton = { TextButton(onClick = { c.forget(); confirmForget = false }) { Text(stringResource(R.string.scan_forget_yes)) } },
                dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

internal fun ago(t: Long) = android.text.format.DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)
    .toString().replaceFirstChar { it.lowercase() }

@Composable
private fun DeviceCard(content: @Composable () -> Unit) {
    OutlinedCard(
        shape = RoundedCornerShape(Spacing.Corner),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) { Column { content() } }
}

/** One dense device row: type icon, name with tags, "IP · type · vendor", and online state as text. Offline rows are muted. */
@Composable
private fun DeviceRow(d: DeviceView, net: NetworkSnapshot, type: DeviceType, onClick: () -> Unit) {
    val muted = !d.online
    val text = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val vendor = vendorOf(d.device.mac)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (muted) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(DeviceIcons.of(type), null, Modifier.size(22.dp), tint = if (muted) secondary else MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    d.device.displayName ?: stringResource(if (d.device.ip == net.ipv4) R.string.scan_this_device_name else R.string.scan_unknown),
                    color = text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (d.isNew) Surface(shape = RoundedCornerShape(6.dp), color = NodusLux.extended.warningContainer, modifier = Modifier.padding(start = 6.dp)) {
                    Text(stringResource(R.string.scan_new), color = NodusLux.extended.onWarningContainer, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            val role = when (d.device.ip) { net.gateway -> stringResource(R.string.scan_gateway); net.ipv4 -> stringResource(R.string.scan_this_device); else -> null }
            Text(
                listOfNotNull(d.device.ip, role, type.label().takeIf { type != DeviceType.UNKNOWN && role == null }, vendor).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            d.device.note?.lineSequence()?.firstOrNull { it.isNotBlank() }?.let { Text(it.trim(), style = MaterialTheme.typography.bodySmall, color = text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(if (muted) R.string.scan_offline else R.string.scan_online), style = MaterialTheme.typography.labelMedium, color = text)
            Text(
                if (muted) ago(d.device.lastSeen) else d.latencyMs?.let { "$it ms" } ?: "",
                style = MaterialTheme.typography.labelSmall, color = secondary, maxLines = 1,
            )
        }
    }
}

@Composable
fun PortsScreen(c: PortController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_ports), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) { c.start() }
        OutlinedTextField(
            value = c.spec, onValueChange = { c.spec = it },
            label = { Text(stringResource(R.string.ports_spec)) },
            supportingText = { Text(stringResource(R.string.ports_spec_hint)) },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        )
        val common = remember { Ports.COMMON.keys.joinToString(",") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(c.spec == common, { c.spec = common }, { Text(stringResource(R.string.ports_common)) })
            FilterChip(c.spec == Ports.ALL, { c.spec = Ports.ALL }, { Text(stringResource(R.string.ports_all)) })
        }
        StartStop(c.running, c::start, c::stop, stringResource(R.string.ports_start))
        if (c.running) LinearProgressIndicator(progress = { c.progress }, modifier = Modifier.fillMaxWidth())
        ErrorLine(c.error)
        if (!c.running && c.progress >= 1f && c.results.isEmpty()) Text(stringResource(R.string.ports_none_open))
        val uri = LocalUriHandler.current
        c.results.forEach { (port, _) ->
            val url = Ports.browserUrl(c.host.trim(), port)
            val openLabel = stringResource(R.string.ports_open_browser)
            ListItem(
                headlineContent = { Text("$port") },
                supportingContent = { Text(url ?: Ports.COMMON[port] ?: stringResource(R.string.ports_unknown_service)) },
                trailingContent = {
                    if (url != null) Icon(NodusIcons.External, openLabel, tint = MaterialTheme.colorScheme.primary)
                    else Text(stringResource(R.string.ports_open), color = MaterialTheme.colorScheme.primary)
                },
                modifier = if (url == null) Modifier else Modifier.clickable(onClickLabel = openLabel) { runCatching { uri.openUri(url) } },
            )
        }
    }
}

@Composable
fun DnsScreen(c: DnsController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_dns), onBack) {
        HostField(c.query, { c.query = it }, stringResource(R.string.dns_hint)) { c.start() }
        StartStop(c.running, c::start, c::stop, stringResource(R.string.dns_start))
        ErrorLine(c.error)
        c.result?.let { r ->
            Text(stringResource(R.string.dns_time, r.ms), style = MaterialTheme.typography.bodySmall)
            r.addresses.forEach { a ->
                ListItem(
                    headlineContent = { Text(a) },
                    supportingContent = { Text(r.reverse[a] ?: stringResource(R.string.dns_no_ptr)) },
                    overlineContent = { Text(if (Ipv4.parse(a) != null) "A" else "AAAA") },
                )
            }
        }
        Text(stringResource(R.string.dns_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun WolScreen(c: WolController, net: NetworkSnapshot, onBack: () -> Unit) {
    LaunchedEffect(net.subnet) {
        net.subnet?.let { if (c.broadcast == "255.255.255.255") c.broadcast = Ipv4.format(it.broadcast) }
    }
    ToolScaffold(stringResource(R.string.tool_wol), onBack) {
        OutlinedTextField(c.name, { c.name = it }, label = { Text(stringResource(R.string.wol_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.mac, { c.mac = it }, label = { Text(stringResource(R.string.wol_mac)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.broadcast, { c.broadcast = it }, label = { Text(stringResource(R.string.wol_broadcast)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(c.port, { c.port = it }, label = { Text(stringResource(R.string.wol_port)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = c::send, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wol_send), maxLines = 1) }
            OutlinedButton(onClick = c::save, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wol_save), maxLines = 1) }
        }
        c.status?.let {
            if (it == "sent") Text(stringResource(R.string.wol_sent), color = MaterialTheme.colorScheme.primary)
            else Text(errorText(it), color = MaterialTheme.colorScheme.error)
        }
        SectionCard(stringResource(R.string.wol_saved_title)) {
            if (c.targets.isEmpty()) Text(stringResource(R.string.wol_saved_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            c.targets.forEachIndexed { n, t ->
                if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    Text(t.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(t.mac, t.broadcast?.let { b -> t.port?.let { "$b:$it" } ?: b }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { c.wake(t) }) { Text(stringResource(R.string.wol_wake)) }
                        TextButton(onClick = { c.edit(t) }) { Text(stringResource(R.string.wol_edit)) }
                        TextButton(onClick = { c.delete(t) }) { Text(stringResource(R.string.wol_delete)) }
                    }
                }
            }
        }
        Text(stringResource(R.string.wol_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun IpCalcScreen(net: NetworkSnapshot, onBack: () -> Unit) {
    var input by rememberSaveable { mutableStateOf(net.ipv4?.let { ip -> net.subnet?.let { "$ip/${it.prefix}" } } ?: "192.168.178.34/24") }
    val subnet = Subnet.parse(input)
    ToolScaffold(stringResource(R.string.tool_ipcalc), onBack) {
        OutlinedTextField(
            input, { input = it },
            label = { Text(stringResource(R.string.ipcalc_input)) },
            supportingText = { Text(stringResource(R.string.ipcalc_hint)) },
            isError = subnet == null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        subnet?.let { s ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                    KeyValue(stringResource(R.string.ipcalc_network), s.toString())
                    KeyValue(stringResource(R.string.ipcalc_mask), Ipv4.format(s.mask))
                    KeyValue(stringResource(R.string.ipcalc_broadcast), Ipv4.format(s.broadcast))
                    KeyValue(stringResource(R.string.ipcalc_first), Ipv4.format(s.firstHost))
                    KeyValue(stringResource(R.string.ipcalc_last), Ipv4.format(s.lastHost))
                    KeyValue(stringResource(R.string.ipcalc_hosts), "%,d".format(Locale.getDefault(), s.hostCount))
                }
            }
        }
    }
}
