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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.ui.theme.Spacing
import de.jamdevlab.noduslux.core.BleNames
import de.jamdevlab.noduslux.core.GattFormat
import de.jamdevlab.noduslux.core.GattProp
import de.jamdevlab.noduslux.net.GattCharInfo
import de.jamdevlab.noduslux.net.GattServiceInfo
import de.jamdevlab.noduslux.net.GattValue

/** Services, characteristics and descriptors of one device; read, subscribe, write. Leaving the screen disconnects. */
@Composable
fun GattScreen(c: GattController, onBack: () -> Unit) {
    val permissions = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()
    ToolScaffold(c.name ?: stringResource(R.string.tool_gatt), onBack) {
        PermissionGate(permissions, stringResource(R.string.gatt_permission)) {
            // Starts once per visit (rotation keeps the state); a tap on "Connect / explore" brought us here.
            LaunchedEffect(Unit) { if (c.state == GattState.IDLE) c.connect() }
            StatusCard(c)
            c.services.forEach { ServiceCard(it, c) }
            if (c.state == GattState.CONNECTED) Text(stringResource(R.string.gatt_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun gattError(code: String): String = when {
    code == "gatt_connect" -> stringResource(R.string.gatt_err_connect)
    code == "gatt_lost" -> stringResource(R.string.gatt_err_lost)
    code == "gatt_timeout" -> stringResource(R.string.gatt_err_timeout)
    code == "gatt_busy" -> stringResource(R.string.gatt_err_busy)
    code == "gatt_no_cccd" -> stringResource(R.string.gatt_err_nocccd)
    code == "gatt_hex" -> stringResource(R.string.gatt_err_hex)
    code.startsWith("gatt_status_") -> stringResource(R.string.gatt_err_status, code.removePrefix("gatt_status_").toIntOrNull() ?: 0)
    else -> code
}

@Composable
private fun StatusCard(c: GattController) {
    OutlinedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.Card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            c.target?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (c.state) {
                    GattState.CONNECTING, GattState.IDLE -> {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.gatt_connecting))
                    }
                    GattState.CONNECTED -> {
                        Icon(NodusIcons.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.gatt_connected, c.mtu, c.services.size))
                    }
                    GattState.FAILED -> {
                        Icon(NodusIcons.Error, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Text(gattError(c.error ?: "gatt_connect"), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (c.state == GattState.FAILED) Button(onClick = c::connect, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.gatt_reconnect)) }
        }
    }
}

@Composable
private fun ServiceCard(s: GattServiceInfo, c: GattController) {
    OutlinedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(top = 14.dp)) {
            Column(Modifier.padding(horizontal = Spacing.Card).padding(bottom = 6.dp)) {
                Text(
                    BleNames.service(s.uuid) ?: stringResource(R.string.gatt_unknown_service),
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() },
                )
                Text(BleNames.shortText(s.uuid), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            s.characteristics.forEach { ch ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CharacteristicRow(s.uuid, ch, c)
            }
        }
    }
}

@Composable
private fun propLabel(p: GattProp) = stringResource(
    when (p) {
        GattProp.READ -> R.string.gatt_prop_read
        GattProp.WRITE -> R.string.gatt_prop_write
        GattProp.WRITE_NO_RESPONSE -> R.string.gatt_prop_write_nr
        GattProp.NOTIFY -> R.string.gatt_prop_notify
        GattProp.INDICATE -> R.string.gatt_prop_indicate
    },
)

@Composable
private fun CharacteristicRow(service: String, ch: GattCharInfo, c: GattController) {
    val key = gattKey(service, ch.uuid)
    val open = c.expanded == key
    val props = GattFormat.props(ch.props)
    val value = c.values[key]
    Column(Modifier.fillMaxWidth().animateContentSize().clickable { c.toggle(key) }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(BleNames.characteristic(ch.uuid) ?: stringResource(R.string.gatt_unknown_char), style = MaterialTheme.typography.bodyLarge)
                Text(BleNames.shortText(ch.uuid), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(props.map { propLabel(it) }.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) NodusIcons.Up else NodusIcons.Down, null)
        }
        // A collapsed row still shows its latest value, so live notifications stay visible.
        if (!open && value != null) ValueView(ch.uuid, value)
        if (open) {
            if (ch.descriptors.isNotEmpty()) {
                Text(stringResource(R.string.gatt_descriptors), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ch.descriptors.forEach { Text((BleNames.descriptor(it) ?: it) + " (" + BleNames.shortText(it) + ")", style = MaterialTheme.typography.bodySmall) }
            }
            if (value != null) ValueView(ch.uuid, value) else if (GattProp.READ in props || GattProp.NOTIFY in props) {
                Text(stringResource(R.string.gatt_no_value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Controls(service, ch, props, c)
        }
    }
}

/** Hex always; UTF-8 text and the known meaning when the bytes allow it. */
@Composable
private fun ValueView(char: String, v: GattValue) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val decoded = GattFormat.decode(BleNames.short(char), v.bytes)
            if (decoded != null) Text("${stringResource(R.string.gatt_value_decoded)}: $decoded", style = MaterialTheme.typography.bodyMedium)
            Text("${stringResource(R.string.gatt_value_hex)}: ${GattFormat.hex(v.bytes).ifEmpty { "–" }}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            val text = GattFormat.text(v.bytes)
            if (text != null) Text("${stringResource(R.string.gatt_value_text)}: $text", style = MaterialTheme.typography.bodySmall)
            if (v.count > 1) Text(stringResource(R.string.gatt_updates, v.count), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Controls(service: String, ch: GattCharInfo, props: List<GattProp>, c: GattController) {
    val key = gattKey(service, ch.uuid)
    if (GattProp.READ in props) OutlinedButton(onClick = { c.read(service, ch.uuid) }, enabled = !c.busy, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.gatt_read))
    }
    if (GattProp.NOTIFY in props || GattProp.INDICATE in props) {
        val on = key in c.subscribed
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.gatt_subscribe), Modifier.weight(1f))
            Switch(on, { c.subscribe(service, ch.uuid, it) }, enabled = !c.busy)
        }
    }
    if (GattProp.WRITE in props || GattProp.WRITE_NO_RESPONSE in props) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val check: @Composable () -> Unit = { Icon(NodusIcons.Check, null, Modifier.size(18.dp)) }
            FilterChip(c.writeAsHex, { c.writeAsHex = true }, { Text(stringResource(R.string.gatt_as_hex)) }, leadingIcon = if (c.writeAsHex) check else null)
            FilterChip(!c.writeAsHex, { c.writeAsHex = false }, { Text(stringResource(R.string.gatt_as_text)) }, leadingIcon = if (!c.writeAsHex) check else null)
        }
        OutlinedTextField(
            c.writeInput, { c.writeInput = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.gatt_write_value)) }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = if (c.writeAsHex) FontFamily.Monospace else FontFamily.Default),
        )
        Button(onClick = { c.write(service, ch.uuid, noResponse = GattProp.WRITE !in props) }, enabled = !c.busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.gatt_write))
        }
    }
    c.error?.let { Text(gattError(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
