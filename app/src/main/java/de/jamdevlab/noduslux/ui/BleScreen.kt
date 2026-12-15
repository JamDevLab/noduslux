package de.jamdevlab.noduslux.ui

import androidx.compose.animation.animateContentSize
import android.Manifest
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.AddressHint
import de.jamdevlab.noduslux.core.Ble
import de.jamdevlab.noduslux.core.BleDevice
import de.jamdevlab.noduslux.core.BleFilter
import de.jamdevlab.noduslux.core.BleList
import de.jamdevlab.noduslux.core.AppleKind
import de.jamdevlab.noduslux.core.BleNames
import de.jamdevlab.noduslux.core.BleSort
import de.jamdevlab.noduslux.core.GattFormat
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.ui.theme.NodusLux
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Bluetooth LE: radar, filter and sort chips, dense device rows, details of the chosen device, GATT explorer entry. */
@Composable
fun BleScreen(c: BleController, open: (Screen) -> Unit, onBack: (() -> Unit)?) {
    val permissions = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN)
    else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    ToolScaffold(stringResource(R.string.devices_bluetooth), onBack, onRefresh = { c.stop(); c.start() }) {
        PermissionGate(permissions, stringResource(R.string.ble_permission)) {
            LaunchedEffect(Unit) { if (c.devices.isEmpty()) c.start() }
            val all = c.order.mapNotNull { c.devices[it] }
            val selected = c.selected?.let { c.devices[it] }
            Radar(all, selected?.address, c.history) { c.selected = it; c.finding = false }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (c.running) R.string.ble_scanning else R.string.ble_stopped, all.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (c.running) TextButton(onClick = c::stop) { Text(stringResource(R.string.stop)) }
                else TextButton(onClick = c::start) { Text(stringResource(R.string.ble_start)) }
            }
            c.error?.let { Text(if (it == "bluetooth_off") stringResource(R.string.ble_off) else it, color = MaterialTheme.colorScheme.error) }
            selected?.let {
                SelectedDevice(it, c, open)
                RssiChartCard(c.rssiHistory.samples(it.address))
                DeviceDetails(it, c.history[it.address].orEmpty(), c.detailsShown) { c.detailsShown = !c.detailsShown }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { open(Screen.Tool(ToolId.TRACKER)) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.ble_tracker_search), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                OutlinedButton(onClick = { open(Screen.Tool(ToolId.BEACON)) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.ble_send_beacon), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
            FilterBar(c)
            val list = BleList.arrange(c.order, c.devices, c.filter, c.sort)
            if (list.isEmpty() && all.isNotEmpty()) Text(stringResource(R.string.ble_no_match), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (list.isNotEmpty()) DeviceList(list, selected?.address) { c.selected = it; c.finding = false }
            Text(stringResource(R.string.ble_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Rows keyed by address. Without keys Compose reuses a row slot for whichever device comes next, so when a new
 * advertisement shifts the list between finger-down and finger-up the tap lands on another device's row.
 */
@Composable
internal fun DeviceList(list: List<BleDevice>, selected: String? = null, onSelect: (String) -> Unit) {
    // shortcut: a plain Column (the screen already scrolls); fine for a few hundred devices, use LazyColumn beyond.
    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) {
        val now = System.currentTimeMillis()
        list.forEachIndexed { i, d ->
            key(d.address) {
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DeviceRow(d, stale = now - d.lastSeen > 15_000, chosen = d.address == selected) { onSelect(d.address) }
            }
        }
    }
}

@Composable
private fun sortLabel(s: BleSort) = stringResource(
    when (s) {
        BleSort.SIGNAL -> R.string.ble_sort_signal
        BleSort.NAME -> R.string.ble_sort_name
        BleSort.LAST_SEEN -> R.string.ble_sort_seen
    },
)

/** Filter chips plus the sort menu in one horizontally scrolling row. */
@Composable
private fun FilterBar(c: BleController) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val f = c.filter
        var menu by remember { mutableStateOf(false) }
        Box {
            AssistChip(onClick = { menu = true }, label = { Text(stringResource(R.string.ble_sort, sortLabel(c.sort)), maxLines = 1) })
            DropdownMenu(menu, { menu = false }) {
                BleSort.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(sortLabel(s)) }, onClick = { c.sort = s; menu = false })
                }
            }
        }
        ToggleChip(f.named, R.string.ble_filter_named) { c.filter = f.copy(named = !f.named) }
        ToggleChip(f.connectable, R.string.ble_filter_connectable) { c.filter = f.copy(connectable = !f.connectable) }
        ToggleChip(f.strong, R.string.ble_filter_strong) { c.filter = f.copy(strong = !f.strong) }
    }
}

/** Filter chip with a check mark when on, so the state is not only a color. */
@Composable
private fun ToggleChip(on: Boolean, label: Int, onClick: () -> Unit) {
    FilterChip(
        on, onClick, { Text(stringResource(label), maxLines = 1) },
        leadingIcon = if (on) ({ Icon(NodusIcons.Check, null, Modifier.size(18.dp)) }) else null,
    )
}

/** Four bars next to the dBm number: the count of filled bars carries the strength, not the color. */
@Composable
private fun SignalBars(rssi: Int) {
    val filled = BleList.bars(rssi)
    val on = MaterialTheme.colorScheme.onSurface
    val off = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.size(width = 22.dp, height = 18.dp)) {
        val w = size.width / 7f
        repeat(4) { i ->
            val h = size.height * (i + 1) / 4f
            drawRect(if (i < filled) on else off, Offset(i * 2 * w, size.height - h), androidx.compose.ui.geometry.Size(w * 1.4f, h))
        }
    }
}

/** Type line: appearance or beacon format, else what the Apple Continuity data reveals. */
@Composable
private fun deviceType(d: BleDevice): String? = d.typeName ?: d.apple?.let { a ->
    a.model ?: stringResource(when (a.kind) {
        AppleKind.AUDIO -> R.string.ble_apple_audio
        AppleKind.WATCH -> R.string.ble_apple_watch
        AppleKind.FIND_MY -> R.string.ble_apple_findmy
        AppleKind.NEARBY -> R.string.ble_apple_nearby
        AppleKind.ACTION -> R.string.ble_apple_action
        AppleKind.HANDOFF -> R.string.ble_apple_handoff
        AppleKind.AIRPLAY -> R.string.ble_apple_airplay
        AppleKind.AIRDROP -> R.string.ble_apple_airdrop
    })
}

@Composable
private fun deviceName(d: BleDevice) = d.name ?: stringResource(R.string.ble_unknown)

@Composable
private fun DeviceRow(d: BleDevice, stale: Boolean, chosen: Boolean, onClick: () -> Unit) {
    val dist = String.format(Locale.getDefault(), "%.0f", d.distanceMeters.coerceAtLeast(1.0))
    val sub = listOfNotNull(deviceType(d), d.company).joinToString(" · ")
    val badge = stringResource(R.string.ble_badge_connectable)
    val desc = stringResource(R.string.ble_row_desc, deviceName(d), d.rssi, dist) + if (d.connectable) ", $badge" else ""
    val rowColor = if (chosen) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val textColor = if (stale) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().background(rowColor).heightIn(min = 56.dp).clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = desc; selected = chosen }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Selection is a tint plus a check mark and bold name, never the tint alone.
        if (chosen) { Icon(NodusIcons.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        SignalBars(d.rssi)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                deviceName(d), color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (chosen) FontWeight.Bold else null,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (sub.isNotEmpty()) Text(
                    sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (d.connectable) {
                    if (sub.isNotEmpty()) Spacer(Modifier.width(6.dp))
                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                        Text(badge, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("${d.rssi} dBm", style = MaterialTheme.typography.labelLarge, color = textColor)
            Text(stringResource(R.string.ble_approx_distance, dist), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Card of the chosen device; "Find" turns the signal into warmer/colder while you walk. */
@Composable
private fun SelectedDevice(d: BleDevice, c: BleController, open: (Screen) -> Unit) {
    val onHero = NodusLux.extended.onHeroContainer
    Card(
        colors = CardDefaults.cardColors(containerColor = NodusLux.extended.heroContainer, contentColor = onHero),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(deviceName(d), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(deviceType(d), d.company).joinToString(" · ").ifEmpty { "BLE" }, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                    Text("${d.rssi}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "dBm · " + stringResource(R.string.ble_approx_distance, String.format(Locale.getDefault(), "%.0f", d.distanceMeters.coerceAtLeast(1.0))),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            if (c.finding) {
                val t = Ble.trend(d.previousRssi, d.rssi)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (t > 0) NodusIcons.Up else if (t < 0) NodusIcons.Down else NodusIcons.Offline, null, Modifier.size(28.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (t > 0) R.string.ble_warmer else if (t < 0) R.string.ble_colder else R.string.ble_same),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    )
                }
                Text(stringResource(R.string.ble_find_hint), style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = ButtonDefaults.buttonColors(containerColor = onHero, contentColor = NodusLux.extended.heroContainer)
                Button(
                    onClick = { c.finding = !c.finding; if (c.finding && !c.running) c.start() },
                    colors = colors, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringResource(if (c.finding) R.string.ble_find_stop else R.string.ble_find), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                if (d.connectable) OutlinedButton(
                    onClick = { open(Screen.Tool(ToolId.GATT, d.address)) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onHero),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.ble_connect), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
        }
    }
}

/** Everything the advertisement says about the chosen device. */
@Composable
private fun DeviceDetails(d: BleDevice, history: List<Int>, shown: Boolean, onToggle: () -> Unit) {
    OutlinedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ble_details), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
                Icon(if (shown) NodusIcons.Up else NodusIcons.Down, null)
            }
            if (!shown) return@Column
            val hint = when (Ble.addressHint(d.address)) {
                AddressHint.PRIVATE -> stringResource(R.string.ble_addr_private)
                AddressHint.STATIC -> stringResource(R.string.ble_addr_static)
                AddressHint.UNKNOWN -> null
            }
            deviceType(d)?.let { KeyValue(stringResource(R.string.ble_d_type), it) }
            KeyValue(stringResource(R.string.ble_d_address), d.address)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // IEEE vendor of the address; random addresses have none.
            vendorOf(d.address, skipRandom = true)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            d.companyId?.let { KeyValue(stringResource(R.string.ble_d_company), (BleNames.company(it) ?: "?") + " (0x%04X)".format(it)) }
            d.txPower?.let { KeyValue(stringResource(R.string.ble_d_tx), "$it dBm") }
            d.intervalMs?.let { KeyValue(stringResource(R.string.ble_d_interval), stringResource(R.string.ble_interval_value, it)) }
            if (d.serviceUuids.isNotEmpty()) {
                Text(stringResource(R.string.ble_d_services), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                d.serviceUuids.forEach { u ->
                    Text(BleNames.service(u)?.let { "$it (${BleNames.shortText(u)})" } ?: BleNames.shortText(u), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (history.size >= 2) {
                Text(stringResource(R.string.ble_d_history), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Sparkline(history)
            }
            d.raw?.takeIf { it.isNotEmpty() }?.let {
                Text(stringResource(R.string.ble_d_raw), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(GattFormat.hex(it), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}

/** Last minute of the smoothed signal; the range is at least 10 dB so noise does not look like movement. */
@Composable
private fun Sparkline(values: List<Int>) {
    val color = MaterialTheme.colorScheme.primary
    val lo = values.min()
    val hi = values.max()
    val desc = stringResource(R.string.ble_history_desc, lo, hi)
    Canvas(Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = desc }) {
        val span = maxOf(hi - lo, 10).toFloat()
        val mid = (hi + lo) / 2f
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = size.height / 2 - (v - mid) / span * size.height * 0.9f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Radar rings in dBm; the labels show the matching rough distance. */
private val RING_DBM = listOf(-60, -75, -90)

/** Average of the last few smoothed samples: the dot moves calmly instead of with every advertisement. */
internal fun radarRssi(d: BleDevice, history: List<Int>): Int = (history.takeLast(5) + d.rssi).let { it.sum() / it.size }

/** Position on the radar (an ellipse that fills the box): stronger = closer to the middle, angle = stable hash of the address. */
private fun radarPoint(d: BleDevice, rssi: Int, c: Offset, rx: Float, ry: Float): Offset {
    val angle = (d.address.hashCode() and 0xFFFF) / 65535.0 * 2 * Math.PI
    val f = ((-35 - rssi).coerceIn(0, 55) / 55f)
    return Offset(c.x + (f * rx * cos(angle)).toFloat(), c.y + (f * ry * sin(angle)).toFloat())
}

/**
 * Radar: rings at -60, -75 and -90 dBm labelled with the rough distance. Tap a dot (nearest one within 24 dp) to
 * select it, the same selection as the list. The nearest three devices and the selected one carry a short name.
 */
@Composable
private fun Radar(devices: List<BleDevice>, selected: String?, history: Map<String, List<Int>>, onSelect: (String) -> Unit) {
    val ring = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surface
    val dot = MaterialTheme.colorScheme.primary
    val sel = MaterialTheme.colorScheme.tertiary
    val label = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val nameStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface)
    val selLabel = MaterialTheme.typography.labelMedium.copy(color = sel, fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val unknown = stringResource(R.string.ble_unknown)
    val selName = devices.firstOrNull { it.address == selected }?.let { it.name ?: unknown }
    val desc = stringResource(R.string.ble_radar_desc, devices.size) + (selName?.let { ", " + stringResource(R.string.ble_radar_selected, it) } ?: "")
    val rssis = devices.associate { it.address to radarRssi(it, history[it.address].orEmpty()) }
    val nearest = devices.sortedByDescending { rssis.getValue(it.address) }.take(3).map { it.address }.toSet()
    val ringLabels = RING_DBM.map { stringResource(R.string.ble_approx_distance_short, String.format(Locale.getDefault(), "%.0f", Ble.distanceMeters(it, -59))) }
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1.5f).semantics { contentDescription = desc }
            .pointerInput(devices, rssis) {
                detectTapGestures { tap ->
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val rx = c.x - 8.dp.toPx(); val ry = c.y - 8.dp.toPx()
                    val points = devices.associate { it.address to radarPoint(it, rssis.getValue(it.address), c, rx, ry).let { p -> p.x to p.y } }
                    Ble.nearest(points, tap.x, tap.y, 24.dp.toPx())?.let(onSelect)
                }
            },
    ) {
        val c = Offset(size.width / 2, size.height / 2)
        val rx = c.x - 8.dp.toPx()
        val ry = c.y - 8.dp.toPx()
        val ringTexts = mutableListOf<Pair<androidx.compose.ui.text.TextLayoutResult, Offset>>()
        val taken = mutableListOf<Rect>() // ring labels and device names already placed
        RING_DBM.forEachIndexed { i, v ->
            val f = (-35 - v) / 55f
            drawOval(ring, Offset(c.x - rx * f, c.y - ry * f), androidx.compose.ui.geometry.Size(2 * rx * f, 2 * ry * f), style = Stroke(1.dp.toPx()))
            // Labels sit on the ring at the top, right of the vertical axis, so they do not stack; drawn last.
            val l = measurer.measure(ringLabels[i], label)
            val tl = Offset(c.x + 3.dp.toPx(), c.y - ry * f - l.size.height / 2f)
            ringTexts += l to tl
            taken += Rect(tl, androidx.compose.ui.geometry.Size(l.size.width.toFloat(), l.size.height.toFloat())).inflate(2.dp.toPx())
        }
        drawCircle(dot, 5.dp.toPx(), c)
        fun name(d: BleDevice, style: androidx.compose.ui.text.TextStyle, p: Offset, gap: Float) {
            val n = d.name ?: unknown
            val l = measurer.measure(if (n.length > 12) n.take(11) + "…" else n, style, maxLines = 1)
            val x = (p.x + gap).let { if (it + l.size.width > size.width) p.x - gap - l.size.width else it }
            val tl = Offset(x, p.y - l.size.height / 2f)
            val r = Rect(tl, androidx.compose.ui.geometry.Size(l.size.width.toFloat(), l.size.height.toFloat()))
            if (taken.none { it.overlaps(r) }) { drawText(l, topLeft = tl); taken += r }
        }
        // Selected one last, so it is on top.
        devices.sortedBy { it.address == selected }.forEach { d ->
            val rssi = rssis.getValue(d.address)
            val p = radarPoint(d, rssi, c, rx, ry)
            if (d.address == selected) {
                // Bigger and ringed, so the selection is not a color alone.
                drawCircle(sel, 9.dp.toPx(), p)
                drawCircle(sel, 14.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                name(d, selLabel, p, 18.dp.toPx())
            } else {
                // Closer devices get bigger dots (5..8 dp).
                drawCircle(dot.copy(alpha = 0.8f), (5 + 3 * ((rssi + 90).coerceIn(0, 50) / 50f)).dp.toPx(), p)
                if (d.address in nearest) name(d, nameStyle, p, 11.dp.toPx())
            }
        }
        val bg = surface.copy(alpha = 0.85f)
        ringTexts.forEach { (l, tl) -> drawRect(bg, tl, androidx.compose.ui.geometry.Size(l.size.width.toFloat(), l.size.height.toFloat())); drawText(l, topLeft = tl) }
    }
}
