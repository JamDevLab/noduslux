package de.jamdevlab.noduslux.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalResources
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Band
import de.jamdevlab.noduslux.core.WifiAnalysis
import de.jamdevlab.noduslux.core.WifiNet
import de.jamdevlab.noduslux.core.channelSummary
import de.jamdevlab.noduslux.core.channelTicks
import de.jamdevlab.noduslux.core.chartRange
import de.jamdevlab.noduslux.core.frequencyOfChannel
import de.jamdevlab.noduslux.ui.theme.NodusLux

/** Channel graph per band plus a per-channel summary below it. */
@Composable
fun ChannelAnalyzer(c: WifiController) {
    val bands = Band.entries.filter { it in c.supportedBands || c.nets.any { n -> n.band == it } }
    val band = c.chartBand?.takeIf { it in bands } ?: c.nets.firstOrNull { it.bssid == c.ownBssid }?.band ?: bands.first()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        bands.forEach { b ->
            FilterChip(
                selected = band == b, onClick = { c.chartBand = b }, label = { Text(b.label, maxLines = 1) },
                leadingIcon = if (band == b) ({ Icon(NodusIcons.Check, null, Modifier.size(18.dp)) }) else null,
            )
        }
    }
    val nets = c.nets.filter { it.band == band }
    ChannelGraph(nets, band, c.ownBssid)
    ChannelSummaryCard(c.nets, band, c.ownBssid)
}

@Composable
private fun ChannelGraph(nets: List<WifiNet>, band: Band, own: String?) {
    val (lo, hi) = chartRange(band, nets)
    val scheme = MaterialTheme.colorScheme
    // Series colors are theme roles; every curve also carries its name, and every second one is dashed.
    val series = listOf(scheme.tertiary, scheme.secondary, NodusLux.extended.warning, scheme.outline)
    val ownColor = scheme.primary
    val axis = scheme.outlineVariant
    val measurer = rememberTextMeasurer()
    val tick = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val ownStyle = MaterialTheme.typography.labelSmall.copy(color = ownColor, fontWeight = FontWeight.Bold)
    val otherStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurface)
    val hidden = stringResource(R.string.wifi_hidden)
    val ownLabel = stringResource(R.string.wifi_graph_label_own, "%s")
    val desc = stringResource(R.string.wifi_chart_desc, nets.size, band.label)
    Canvas(Modifier.fillMaxWidth().height(240.dp).semantics { contentDescription = desc }) {
        val left = 30.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        val top = 6.dp.toPx()
        fun x(mhz: Float) = left + (mhz - lo) / (hi - lo) * (size.width - left - 4.dp.toPx())
        fun y(rssi: Int) = bottom - ((rssi + 100).coerceIn(0, 60) / 60f) * (bottom - top)
        listOf(-90, -80, -70, -60, -50, -40).forEach { v ->
            drawLine(axis.copy(alpha = 0.5f), Offset(left, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
            val l = measurer.measure("$v", tick)
            drawText(l, topLeft = Offset(left - l.size.width - 3.dp.toPx(), y(v) - l.size.height / 2f))
        }
        drawLine(axis, Offset(left, bottom), Offset(size.width, bottom), 1.dp.toPx())
        var lastEnd = -1f
        channelTicks(band).forEach { ch ->
            val f = frequencyOfChannel(ch, band).toFloat()
            if (f < lo || f > hi) return@forEach
            val l = measurer.measure(ch.toString(), tick)
            val px = x(f) - l.size.width / 2f
            if (px < lastEnd + 8.dp.toPx() || px + l.size.width > size.width) return@forEach
            drawText(l, topLeft = Offset(px, bottom + 2.dp.toPx()))
            lastEnd = px + l.size.width
        }
        // Own network last, so it lies on top; the strongest of the others first, so their labels win a collision.
        val ordered = nets.filter { it.bssid != own }.sortedByDescending { it.rssi } + nets.filter { it.bssid == own }
        val drawn = ordered.filter { it.bssid != own }.withIndex().associate { it.value.bssid to it.index }
        ordered.forEach { n ->
            val isOwn = n.bssid == own
            val i = drawn[n.bssid] ?: 0
            val color = if (isOwn) ownColor else series[i % series.size]
            val l = x(n.centerMhz - n.widthMhz / 2f)
            val r = x(n.centerMhz + n.widthMhz / 2f)
            val t = y(n.rssi)
            val slope = minOf((r - l) * 0.15f, 8.dp.toPx())
            val path = Path().apply {
                moveTo(l, bottom); lineTo(l + slope, t); lineTo(r - slope, t); lineTo(r, bottom)
            }
            val fill = Path().apply { addPath(path); close() }
            drawPath(fill, color.copy(alpha = if (isOwn) 0.28f else 0.12f), style = Fill)
            drawPath(
                path, color,
                style = Stroke(
                    if (isOwn) 3.dp.toPx() else 1.5.dp.toPx(), join = StrokeJoin.Round,
                    pathEffect = if (!isOwn && i % 2 == 1) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 4.dp.toPx())) else null,
                ),
            )
        }
        // Labels last, on a surface halo so curves never cut through them. Own network first, then strongest; colliding labels are skipped.
        val labelRects = mutableListOf<Rect>()
        (ordered.filter { it.bssid == own } + ordered.filter { it.bssid != own }).forEach { n ->
            val isOwn = n.bssid == own
            val name = (n.ssid ?: hidden).let { if (isOwn) ownLabel.replace("%s", it) else it }
            val text = measurer.measure(
                name, if (isOwn) ownStyle else otherStyle,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = 150.dp.roundToPx()),
            )
            val pad = 2.dp.toPx()
            val w = text.size.width + 2 * pad
            val h = text.size.height + 2 * pad
            val rect = Rect(
                Offset((x(n.centerMhz.toFloat()) - w / 2f).coerceIn(left, size.width - w), (y(n.rssi) - h - 2.dp.toPx()).coerceAtLeast(0f)),
                androidx.compose.ui.geometry.Size(w, h),
            )
            if (labelRects.none { it.overlaps(rect) }) {
                drawRoundRect(scheme.surface.copy(alpha = 0.85f), rect.topLeft, rect.size, androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                drawText(text, topLeft = rect.topLeft + Offset(pad, pad))
                labelRects += rect
            }
        }
    }
}

/** One row per channel with networks, plus the recommended one; the tip is text, the tick mark is an icon. */
@Composable
private fun ChannelSummaryCard(all: List<WifiNet>, band: Band, own: String?) {
    val best = WifiAnalysis.recommend(band, all, own)
    val rows = channelSummary(band, all, listOfNotNull(best))
    SectionCard(stringResource(R.string.wifi_ch_title, band.label)) {
        Text(
            if (best != null) stringResource(R.string.wifi_ch_tip, best) else stringResource(R.string.wifi_ch_tip_none),
            style = MaterialTheme.typography.bodyMedium,
        )
        rows.forEach { r ->
            val line = if (r.strongest != null) LocalResources.current.getQuantityString(R.plurals.wifi_ch_line, r.count, r.count, r.strongest) else stringResource(R.string.wifi_ch_empty)
            val rec = r.channel == best
            val desc = stringResource(R.string.wifi_ch_row_desc, r.channel, line) + if (rec) ", " + stringResource(R.string.wifi_ch_recommended) else ""
            Row(
                Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) { contentDescription = desc },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.net_channel, r.channel), style = MaterialTheme.typography.bodyMedium, fontWeight = if (rec) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.width(80.dp))
                Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (rec) {
                    Icon(NodusIcons.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.wifi_ch_recommended), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}
