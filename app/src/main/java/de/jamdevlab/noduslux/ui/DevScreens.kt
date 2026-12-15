package de.jamdevlab.noduslux.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import de.jamdevlab.noduslux.core.MqttTree
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.core.Mqtt
import de.jamdevlab.noduslux.core.Snmp
import java.text.DateFormat
import java.util.Date
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.ui.theme.Spacing
import de.jamdevlab.noduslux.core.OuiResult
import de.jamdevlab.noduslux.data.OuiAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Vendor text for a MAC/BSSID: the vendor, "random/private address", or null when unknown.
 * [skipRandom] hides the random label (BLE: random addresses are normal there and say nothing).
 */
@Composable
fun vendorOf(mac: String?, skipRandom: Boolean = false): String? {
    val context = LocalContext.current
    val result by produceState<OuiResult>(OuiResult.Unknown, mac) {
        value = if (mac.isNullOrBlank()) OuiResult.Unknown
        else withContext(Dispatchers.IO) { runCatching { OuiAsset.get(context).lookup(mac) }.getOrDefault(OuiResult.Unknown) }
    }
    return when (val r = result) {
        is OuiResult.Vendor -> r.name
        OuiResult.Random -> if (skipRandom) null else stringResource(R.string.oui_random)
        OuiResult.Unknown -> null
    }
}

// ---------------------------------------------------------------- MQTT and SNMP

@Composable
private fun DevRunRow(running: Boolean, label: String, onStart: () -> Unit, onStop: () -> Unit, status: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (running) OutlinedButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        else Button(onClick = onStart) { Text(label) }
        Spacer(Modifier.width(12.dp))
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DevError(code: String?) {
    code ?: return
    val text = when {
        code.startsWith("mqtt_refused_") -> stringResource(R.string.mqtt_refused, Mqtt.REFUSED[code.removePrefix("mqtt_refused_").toIntOrNull()] ?: code.removePrefix("mqtt_refused_"))
        code == "mqtt_not_connected" -> stringResource(R.string.mqtt_not_connected)
        code == "mqtt_bad_topic" -> stringResource(R.string.mqtt_bad_topic)
        code == "invalid_oid" -> stringResource(R.string.snmp_invalid_oid)
        code == "snmp_timeout" -> stringResource(R.string.snmp_timeout)
        code == "snmp_bad_reply" -> stringResource(R.string.snmp_bad_reply)
        code.startsWith("snmp_error_") -> stringResource(R.string.snmp_error, code.removePrefix("snmp_error_"))
        else -> errorText(code)
    }
    Text(text, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun DevHint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MqttScreen(c: MqttController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_mqtt), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) { c.start() }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = c.port, onValueChange = { c.port = it.filter(Char::isDigit).take(5) }, singleLine = true,
                label = { Text(stringResource(R.string.tcp_port)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            Row(Modifier.weight(1f).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("TLS", Modifier.weight(1f))
                Switch(checked = c.tls, onCheckedChange = {
                    c.tls = it
                    // Follow the standard ports unless the user typed another one.
                    if (c.port == "1883" && it) c.port = "8883" else if (c.port == "8883" && !it) c.port = "1883"
                })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(c.user, { c.user = it }, singleLine = true, label = { Text(stringResource(R.string.mqtt_user)) }, modifier = Modifier.weight(1f))
            OutlinedTextField(
                c.password, { c.password = it }, singleLine = true, label = { Text(stringResource(R.string.mqtt_password)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(c.topic, { c.topic = it }, singleLine = true, label = { Text(stringResource(R.string.mqtt_topic)) }, modifier = Modifier.fillMaxWidth())
        DevRunRow(
            c.running, stringResource(R.string.mqtt_connect), c::start, c::stop,
            if (c.connected) stringResource(R.string.mqtt_connected, c.count) else if (c.running) stringResource(R.string.mqtt_connecting) else "",
        )
        DevError(c.error)
        if (c.connected) SectionCard(stringResource(R.string.mqtt_publish)) {
            OutlinedTextField(c.pubTopic, { c.pubTopic = it }, singleLine = true, label = { Text(stringResource(R.string.mqtt_topic)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                c.pubPayload, { c.pubPayload = it }, label = { Text(stringResource(R.string.mqtt_payload)) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), minLines = 2, modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = c::publishOnce) { Text(stringResource(R.string.mqtt_publish_once)) }
        }
        if (c.messages.isNotEmpty()) {
            val views = listOf(false to R.string.mqtt_view_list, true to R.string.mqtt_view_tree)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                views.forEachIndexed { i, (tree, label) ->
                    SegmentedButton(selected = c.treeView == tree, onClick = { c.treeView = tree }, shape = SegmentedButtonDefaults.itemShape(i, views.size)) { Text(stringResource(label)) }
                }
            }
            val time = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
            if (c.treeView) MqttTreeView(c, time)
            else SectionCard(stringResource(R.string.mqtt_messages, c.count)) {
                c.messages.forEachIndexed { n, m ->
                    if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column {
                        Text(m.topic, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(m.text.ifEmpty { "–" }, style = MaterialTheme.typography.bodyMedium, fontFamily = if (m.hex) FontFamily.Monospace else null, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(time.format(Date(m.time)), stringResource(R.string.mqtt_retained).takeIf { m.retained }, stringResource(R.string.mqtt_hex).takeIf { m.hex }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        DevHint(stringResource(R.string.mqtt_hint))
    }
}

/** Topic tree: tap a folder to open it, tap a topic to see its last values. */
@Composable
private fun MqttTreeView(c: MqttController, time: DateFormat) {
    val rows = remember(c.treeVersion, c.expanded) { c.tree.rows(c.expanded) }
    SectionCard(stringResource(R.string.mqtt_topics, c.tree.nodeCount)) {
        rows.forEach { r ->
            val n = r.node
            val open = r.expanded
            val state = stringResource(if (open) R.string.mqtt_expanded else R.string.mqtt_collapsed)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { c.toggle(n) }
                    .semantics { if (n.hasChildren) stateDescription = state }
                    .padding(start = (minOf(r.depth, 8) * 16).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (n.hasChildren) Icon(if (open) NodusIcons.Down else NodusIcons.Right, null, Modifier.size(24.dp)) else Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(n.name.ifEmpty { "/" }, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontWeight = if (n.hasChildren) FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    n.last?.let { v ->
                        Text(
                            v.text.ifEmpty { "–" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = if (v.hex) FontFamily.Monospace else null, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val countText = stringResource(R.string.mqtt_node_count, n.count)
                Text(
                    n.count.toString(), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { contentDescription = countText }.padding(start = 8.dp),
                )
            }
            if (c.selected == n.path && n.last != null) Column(Modifier.padding(start = (minOf(r.depth, 8) * 16 + 30).dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                n.history.forEach { v ->
                    Column {
                        Text(
                            listOfNotNull(time.format(Date(v.time)), stringResource(R.string.mqtt_retained).takeIf { v.retained }, stringResource(R.string.mqtt_hex).takeIf { v.hex }).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SelectionContainer { Text(v.text.ifEmpty { "–" }, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, maxLines = 8, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (c.tree.dropped > 0) DevHint(stringResource(R.string.mqtt_tree_full, MqttTree.MAX_NODES, c.tree.dropped))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnmpScreen(c: SnmpController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_snmp), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) { c.walk("1.3.6.1.2.1.1") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(c.community, { c.community = it }, singleLine = true, label = { Text(stringResource(R.string.snmp_community)) }, modifier = Modifier.weight(1f))
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                listOf("v1", "v2c").forEachIndexed { i, label ->
                    SegmentedButton(selected = c.v2c == (i == 1), onClick = { c.v2c = i == 1 }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { c.walk("1.3.6.1.2.1.1") }, enabled = !c.running) { Text(stringResource(R.string.snmp_system)) }
            OutlinedButton(onClick = { c.walk("1.3.6.1.2.1.2.2.1") }, enabled = !c.running) { Text(stringResource(R.string.snmp_interfaces)) }
        }
        OutlinedTextField(
            c.oid, { c.oid = it }, singleLine = true, label = { Text(stringResource(R.string.snmp_oid)) },
            placeholder = { Text("1.3.6.1.2.1.1.1.0") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = c::get, enabled = !c.running) { Text(stringResource(R.string.snmp_get)) }
            Button(onClick = { c.walk() }, enabled = !c.running) { Text(stringResource(R.string.snmp_walk)) }
            if (c.running) OutlinedButton(onClick = c::stop) { Text(stringResource(R.string.stop)) }
        }
        DevError(c.error)
        if (c.rows.isNotEmpty()) SectionCard(stringResource(R.string.snmp_result, c.rows.size)) {
            c.rows.forEachIndexed { n, vb ->
                if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    Text(Snmp.name(vb.oid), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(Snmp.format(vb.oid, vb.value), style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        } else if (c.finished && c.error == null) Text(stringResource(R.string.snmp_empty))
        DevHint(stringResource(R.string.snmp_hint))
    }
}
