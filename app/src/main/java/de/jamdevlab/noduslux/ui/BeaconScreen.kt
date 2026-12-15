package de.jamdevlab.noduslux.ui

import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.ui.theme.Spacing

/** "Beacon senden": the phone advertises an iBeacon or Eddystone frame for 1 to 10 minutes, only after a tap. */
@Composable
fun BeaconScreen(c: BeaconController, onBack: (() -> Unit)?) {
    val permissions = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_ADVERTISE) else emptyList()
    ToolScaffold(stringResource(R.string.tool_beacon), onBack) {
        PermissionGate(permissions, stringResource(R.string.beacon_permission)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                BeaconKindOption.entries.forEach { k ->
                    FilterChip(
                        selected = c.kind == k, onClick = { if (!c.running) c.kind = k },
                        label = { Text(stringResource(k.label)) },
                        leadingIcon = if (c.kind == k) ({ androidx.compose.material3.Icon(NodusIcons.Check, null, Modifier.padding(2.dp)) }) else null,
                    )
                }
            }
            val on = !c.running
            when (c.kind) {
                BeaconKindOption.IBEACON -> {
                    Field(c.uuid, { c.uuid = it }, R.string.beacon_uuid, on, false)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                        Field(c.major, { c.major = it }, R.string.beacon_major, on, true, modifier = Modifier.weight(1f))
                        Field(c.minor, { c.minor = it }, R.string.beacon_minor, on, true, modifier = Modifier.weight(1f))
                    }
                }
                BeaconKindOption.EDDYSTONE_UID -> {
                    Field(c.namespace, { c.namespace = it }, R.string.beacon_namespace, on, false)
                    Field(c.instance, { c.instance = it }, R.string.beacon_instance, on, false)
                }
                BeaconKindOption.EDDYSTONE_URL -> Field(c.url, { c.url = it }, R.string.beacon_url, on, false)
            }
            Field(c.tx, { c.tx = it }, R.string.beacon_tx, on, true)
            Text(stringResource(R.string.beacon_duration, c.minutes), style = MaterialTheme.typography.bodyMedium)
            Slider(
                c.minutes.toFloat(), { c.minutes = it.toInt() }, valueRange = 1f..10f, steps = 8, enabled = on,
                modifier = Modifier.heightIn(min = 48.dp),
            )
            if (c.running) Button(onClick = c::stop, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.beacon_stop, c.remainingSec / 60, c.remainingSec % 60))
            } else Button(onClick = c::start, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.beacon_start)) }
            c.error?.let {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(stringResource(beaconErrorText(it)), Modifier.padding(Spacing.Card), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (c.running) Text(stringResource(R.string.beacon_running), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.beacon_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun beaconErrorText(key: String) = when (key) {
    "bluetooth_off" -> R.string.beacon_err_off
    "unsupported" -> R.string.beacon_err_unsupported
    "permission" -> R.string.beacon_err_permission
    "too_many" -> R.string.beacon_err_busy
    "invalid_uuid" -> R.string.beacon_err_uuid
    "invalid_number" -> R.string.beacon_err_number
    "invalid_namespace" -> R.string.beacon_err_namespace
    "invalid_url" -> R.string.beacon_err_url
    else -> R.string.beacon_err_failed
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: Int, enabled: Boolean, number: Boolean, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(stringResource(label)) },
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
    )
}
