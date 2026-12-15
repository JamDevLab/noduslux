package de.jamdevlab.noduslux.ui

import androidx.compose.animation.animateContentSize
import android.Manifest
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.SuspectReason
import de.jamdevlab.noduslux.core.TrackerKind
import de.jamdevlab.noduslux.core.TrackerState
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing

/** "Tracker-Suche": lists AirTags, SmartTags, Tile and other trackers nearby and flags the ones that stay with you. */
@Composable
fun TrackerScreen(c: TrackerController, onFind: (String) -> Unit, onBack: (() -> Unit)?) {
    val permissions = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    ToolScaffold(stringResource(R.string.tool_tracker), onBack) {
        PermissionGate(permissions, stringResource(R.string.tracker_permission)) {
            LaunchedEffect(Unit) { if (c.rows.isEmpty()) c.start() }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
                    Text(stringResource(R.string.tracker_intro), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.tracker_rotation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(if (c.locationUsed) R.string.tracker_loc_on else R.string.tracker_loc_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (c.running) R.string.tracker_scanning else R.string.tracker_stopped, c.rows.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (c.running) TextButton(onClick = c::stop) { Text(stringResource(R.string.stop)) }
                else TextButton(onClick = c::start) { Text(stringResource(R.string.ble_start)) }
            }
            c.error?.let { Text(if (it == "bluetooth_off") stringResource(R.string.ble_off) else it, color = MaterialTheme.colorScheme.error) }
            if (c.rows.isEmpty() && c.running) Text(stringResource(R.string.tracker_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            c.rows.forEach { TrackerCard(it, c, onFind) }
            HelpCard()
        }
    }
}

@Composable
private fun kindName(k: TrackerKind) = stringResource(
    when (k) {
        TrackerKind.AIRTAG -> R.string.tracker_kind_airtag
        TrackerKind.FIND_MY_ACCESSORY -> R.string.tracker_kind_findmy
        TrackerKind.APPLE_DEVICE -> R.string.tracker_kind_apple
        TrackerKind.SAMSUNG -> R.string.tracker_kind_samsung
        TrackerKind.TILE -> R.string.tracker_kind_tile
        TrackerKind.GOOGLE -> R.string.tracker_kind_google
        TrackerKind.CHIPOLO -> R.string.tracker_kind_chipolo
        TrackerKind.PEBBLEBEE -> R.string.tracker_kind_pebblebee
        TrackerKind.DULT -> R.string.tracker_kind_dult
    },
)

@Composable
private fun TrackerCard(r: TrackerRow, c: TrackerController, onFind: (String) -> Unit) {
    val suspect = r.reasons.isNotEmpty()
    val open = c.selected == r.address
    val state = stringResource(
        when (r.info.state) {
            TrackerState.SEPARATED -> R.string.tracker_state_separated
            TrackerState.NEAR_OWNER -> R.string.tracker_state_near
            TrackerState.UNKNOWN -> R.string.tracker_state_unknown
        },
    )
    val minutes = ((r.lastSeen - r.firstSeen) / 60_000).toInt()
    val meta = stringResource(R.string.tracker_meta, minutes, r.count, r.rssi)
    val name = kindName(r.info.kind)
    // A suspect card gets the error container plus a warning icon and the words "follows me": never color alone.
    val container = if (suspect) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    OutlinedCard(
        shape = RoundedCornerShape(Spacing.Corner), colors = CardDefaults.outlinedCardColors(containerColor = container), modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { c.selected = if (open) null else r.address }
                    .semantics(mergeDescendants = true) { contentDescription = "$name, $state, $meta" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (suspect) { Icon(NodusIcons.Warning, null, Modifier.size(22.dp)); Spacer(Modifier.width(8.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(state, style = MaterialTheme.typography.bodySmall)
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (open) NodusIcons.Up else NodusIcons.Down, null)
            }
            if (suspect) {
                Text(stringResource(R.string.tracker_follows), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                r.reasons.forEach {
                    Text(stringResource(if (it == SuspectReason.LONG_TIME) R.string.tracker_reason_time else R.string.tracker_reason_moved), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (open) {
                RssiChartCard(r.samples)
                SoundSection(r, c)
                OutlinedButton(onClick = { onFind(r.address) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.tracker_find)) }
            }
        }
    }
}

@Composable
private fun SoundSection(r: TrackerRow, c: TrackerController) {
    val now = c.sound?.takeIf { it.first == r.address }?.second
    if (r.info.canPlaySound) {
        Button(onClick = { c.playSound(r.address) }, enabled = now != SoundState.CONNECTING, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.tracker_play))
        }
    } else {
        Text(stringResource(if (r.info.state == TrackerState.NEAR_OWNER) R.string.tracker_sound_near else R.string.tracker_sound_none), style = MaterialTheme.typography.bodySmall)
    }
    now?.let {
        Text(
            stringResource(
                when (it) {
                    SoundState.CONNECTING -> R.string.tracker_sound_connecting
                    SoundState.SENT -> R.string.tracker_sound_sent
                    SoundState.UNSUPPORTED -> R.string.tracker_sound_unsupported
                    SoundState.FAILED -> R.string.tracker_sound_failed
                },
            ),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
            color = if (it == SoundState.SENT || it == SoundState.CONNECTING) MaterialTheme.colorScheme.onSurface else NodusLux.extended.warning,
        )
    }
}

@Composable
private fun HelpCard() {
    OutlinedCard(shape = RoundedCornerShape(Spacing.Corner), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
            Text(stringResource(R.string.tracker_help_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.tracker_help_body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
