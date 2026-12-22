package de.jamdevlab.noduslux.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.AddressHint
import de.jamdevlab.noduslux.core.Ble
import de.jamdevlab.noduslux.core.BleDevice
import de.jamdevlab.noduslux.core.BleNames
import de.jamdevlab.noduslux.core.GattFormat
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import java.util.Locale

/** The chosen device in a sheet: half height keeps the radar visible while finding it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BleDetailSheet(d: BleDevice, c: BleController, open: (Screen) -> Unit) {
    ModalBottomSheet(onDismissRequest = { c.selected = null; c.finding = false }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = Spacing.Edge, end = Spacing.Edge, bottom = Spacing.Edge),
            verticalArrangement = Arrangement.spacedBy(Spacing.Gap),
        ) {
            SelectedDevice(d, c, open)
            RssiChartCard(c.rssiHistory.samples(d.address))
            DeviceDetails(d, c.history[d.address].orEmpty(), c.detailsShown) { c.detailsShown = !c.detailsShown }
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
