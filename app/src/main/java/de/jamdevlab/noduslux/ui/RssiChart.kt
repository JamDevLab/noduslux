package de.jamdevlab.noduslux.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.RssiChart
import de.jamdevlab.noduslux.core.RssiSample
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing

// Same thresholds as QualityScale.wifiRssi (>= -60 good, >= -75 fair); the axis shows -30..-100 dBm.
private const val GOOD_DBM = -60
private const val FAIR_DBM = -75
private const val TOP_DBM = -30f
private const val BOTTOM_DBM = -100f

/**
 * Signal of the chosen device over the last minutes: smoothed line on good/fair/poor bands that are also named in
 * text, min/max/now above, and whether the signal is rising (warmer) or falling (colder).
 */
@Composable
internal fun RssiChartCard(samples: List<RssiSample>) {
    if (samples.size < 2) return
    val raw = samples.map { it.rssi }
    val smooth = RssiChart.smooth(raw)
    val trend = RssiChart.trend(raw)
    val now = raw.last()
    val trendText = stringResource(if (trend > 0) R.string.chart_warmer else if (trend < 0) R.string.chart_colder else R.string.chart_steady)
    val spanMs = maxOf(samples.last().time - samples.first().time, 60_000L)
    val minutes = ((spanMs + 59_999) / 60_000).toInt()
    val desc = stringResource(R.string.chart_desc, now, raw.min(), raw.max(), trendText)
    val line = MaterialTheme.colorScheme.onSurface
    val good = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val fair = NodusLux.extended.warning.copy(alpha = 0.18f)
    val poor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val bandNames = listOf(R.string.chart_good, R.string.chart_fair, R.string.chart_poor).map { stringResource(it) }
    OutlinedCard(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(Spacing.Corner),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
            Text(stringResource(R.string.chart_title, minutes), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.chart_stats, now, raw.min(), raw.max()), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Direction is an icon and words, not a color.
                Icon(if (trend > 0) NodusIcons.Up else if (trend < 0) NodusIcons.Down else NodusIcons.Offline, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(trendText, style = MaterialTheme.typography.bodyMedium)
            }
            Canvas(Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = desc }) {
                val left = 30.dp.toPx()
                val w = size.width - left
                fun y(dbm: Float) = (TOP_DBM - dbm.coerceIn(BOTTOM_DBM, TOP_DBM)) / (TOP_DBM - BOTTOM_DBM) * size.height
                val edges = listOf(TOP_DBM, GOOD_DBM.toFloat(), FAIR_DBM.toFloat(), BOTTOM_DBM)
                listOf(good, fair, poor).forEachIndexed { i, c ->
                    drawRect(c, Offset(left, y(edges[i])), androidx.compose.ui.geometry.Size(w, y(edges[i + 1]) - y(edges[i])))
                    val t = measurer.measure(bandNames[i], label)
                    drawText(t, topLeft = Offset(size.width - t.size.width - 4.dp.toPx(), y(edges[i]) + 2.dp.toPx()))
                }
                listOf(GOOD_DBM, FAIR_DBM, -90).forEach { v ->
                    drawLine(grid, Offset(left, y(v.toFloat())), Offset(size.width, y(v.toFloat())), 1.dp.toPx())
                    val t = measurer.measure(v.toString(), label)
                    drawText(t, topLeft = Offset(left - t.size.width - 4.dp.toPx(), y(v.toFloat()) - t.size.height / 2f))
                }
                val t0 = samples.last().time - spanMs
                val path = Path()
                smooth.forEachIndexed { i, v ->
                    val p = Offset(left + w * (samples[i].time - t0) / spanMs, y(v.toFloat()))
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(line, 4.dp.toPx(), Offset(size.width, y(smooth.last().toFloat())))
            }
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.chart_ago, minutes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.chart_now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
