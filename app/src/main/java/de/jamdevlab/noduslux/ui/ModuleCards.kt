package de.jamdevlab.noduslux.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.QualityScale

@Composable
internal fun SurveyCard(c: ModuleController) {
    SectionCard(stringResource(R.string.module_channels)) {
        Text(stringResource(R.string.module_channels_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = c::survey, enabled = c.busy == null && !c.apOn, modifier = Modifier.heightIn(min = 44.dp)) {
            Text(stringResource(if (c.busy == "survey") R.string.module_measuring else R.string.module_measure))
        }
        if (c.apOn) Text(stringResource(R.string.module_channels_ap), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        c.survey.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp)) {
                Text(stringResource(R.string.net_channel, s.channel), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp), maxLines = 1)
                LinearProgressIndicator(progress = { s.busyPercent / 100f }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.width(112.dp), horizontalAlignment = Alignment.End) {
                    QualityLabel(QualityScale.channelUtilizationPercent(s.busyPercent.toDouble()), "${s.busyPercent} %", compact = true)
                    if (s.deauth > 0) QualityLabel(if (s.deauth > 10) Quality.POOR else Quality.FAIR, stringResource(R.string.module_deauth, s.deauth), compact = true)
                }
            }
        }
    }
}

@Composable
internal fun ApCard(c: ModuleController) {
    SectionCard(stringResource(R.string.module_ap)) {
        if (!c.apOn) {
            Text(stringResource(R.string.module_ap_hint, ModuleController.AP_MINUTES), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(c.apSsid, { c.apSsid = it.take(32) }, label = { Text(stringResource(R.string.module_ap_ssid)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val passOk = c.apPass.isEmpty() || c.apPass.length in 8..63
            OutlinedTextField(
                c.apPass, { c.apPass = it.take(63) }, singleLine = true, isError = !passOk,
                label = { Text(stringResource(R.string.module_ap_pass)) },
                supportingText = { Text(stringResource(R.string.module_ap_pass_hint)) },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(1, 6, 11).forEach { ch -> FilterChip(selected = c.apChannel == ch, onClick = { c.apChannel = ch }, label = { Text(stringResource(R.string.net_channel, ch)) }) }
            }
            Button(onClick = c::apStart, enabled = c.busy == null && passOk && c.apSsid.isNotBlank(), modifier = Modifier.heightIn(min = 44.dp)) {
                Text(stringResource(R.string.module_ap_start))
            }
        } else {
            QualityLabel(Quality.GOOD, stringResource(R.string.module_ap_running, c.apSsid, c.apChannel), compact = true)
            if (c.clients.isEmpty()) Text(stringResource(R.string.module_ap_no_clients), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            c.clients.forEach { cl ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(cl.ip ?: "–", style = MaterialTheme.typography.bodyLarge)
                        Text(listOfNotNull(cl.mac, vendorOf(cl.mac)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    QualityLabel(QualityScale.wifiRssi(cl.rssi), "${cl.rssi} dBm", compact = true)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = c::refreshClients, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.refresh)) }
                Button(onClick = c::apStop, enabled = c.busy == null, modifier = Modifier.heightIn(min = 44.dp)) { Text(stringResource(R.string.stop)) }
            }
        }
    }
}

@Composable
internal fun NetsCard(c: ModuleController) {
    SectionCard(stringResource(R.string.module_scan)) {
        TextButton(onClick = c::scan, enabled = c.busy == null) {
            Text(stringResource(if (c.busy == "scan") R.string.module_scanning else R.string.module_scan_start))
        }
        c.nets.forEach { n ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.ssid.ifEmpty { stringResource(R.string.module_hidden) }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.net_channel, n.channel) + " · " + n.auth.uppercase() + " · " + n.bssid + (vendorOf(n.bssid)?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                QualityLabel(QualityScale.wifiRssi(n.rssi), "${n.rssi} dBm", compact = true)
            }
        }
    }
}
