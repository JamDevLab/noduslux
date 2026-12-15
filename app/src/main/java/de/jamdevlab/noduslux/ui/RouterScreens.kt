package de.jamdevlab.noduslux.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.CallType
import de.jamdevlab.noduslux.core.Fritz
import de.jamdevlab.noduslux.core.MeshEntry
import de.jamdevlab.noduslux.core.MeshRole
import de.jamdevlab.noduslux.core.MeshWarning
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.ui.theme.NodusLux
import androidx.compose.foundation.layout.padding
import de.jamdevlab.noduslux.core.RouterBlock
import de.jamdevlab.noduslux.core.RouterField
import de.jamdevlab.noduslux.net.NetworkSnapshot
import de.jamdevlab.noduslux.ui.theme.Spacing

@StringRes
private fun RouterField.label(): Int = when (this) {
    RouterField.STATUS -> R.string.rf_status
    RouterField.SYNC_DOWN -> R.string.rf_sync_down
    RouterField.SYNC_UP -> R.string.rf_sync_up
    RouterField.MAX_DOWN -> R.string.rf_max_down
    RouterField.MAX_UP -> R.string.rf_max_up
    RouterField.ATTEN_DOWN -> R.string.rf_atten_down
    RouterField.ATTEN_UP -> R.string.rf_atten_up
    RouterField.SNR_DOWN -> R.string.rf_snr_down
    RouterField.SNR_UP -> R.string.rf_snr_up
    RouterField.CRC -> R.string.rf_crc
    RouterField.FEC -> R.string.rf_fec
    RouterField.ERRORED_SECS -> R.string.rf_errored
    RouterField.SEVERE_SECS -> R.string.rf_severe
    RouterField.SENT -> R.string.rf_sent
    RouterField.RECEIVED -> R.string.rf_received
    RouterField.ACCESS_TYPE -> R.string.rf_access
    RouterField.LINK_STATUS -> R.string.rf_link
    RouterField.EXTERNAL_IP -> R.string.rf_external_ip
    RouterField.UPTIME -> R.string.rf_uptime
    RouterField.SSID -> R.string.rf_ssid
    RouterField.CHANNEL -> R.string.rf_channel
    RouterField.STANDARD -> R.string.rf_standard
    RouterField.CLIENTS -> R.string.rf_clients
}

/** "Not available" for boxes without the service (cable, fiber); every other code gets its own sentence. */
@Composable
private fun routerErrorText(code: String): String = when {
    code == "router_need_password" -> stringResource(R.string.router_need_password)
    code == "router_auth" -> stringResource(R.string.router_auth)
    code == "router_auth_unsupported" -> stringResource(R.string.router_auth_unsupported)
    code == "router_timeout" -> stringResource(R.string.router_timeout)
    code == "router_unreachable" -> stringResource(R.string.router_unreachable)
    code == "router_missing_service" || code == "router_fault_401" || code == "router_http_404" -> stringResource(R.string.router_unavailable)
    code == "router_mesh_parse" -> stringResource(R.string.router_mesh_parse)
    code == "router_fault_606" -> stringResource(R.string.router_fault_606)
    code == "router_fault_501" -> stringResource(R.string.router_fault_501)
    code == "router_fault_820" -> stringResource(R.string.router_fault_820)
    code.startsWith("router_fault_") -> stringResource(R.string.router_fault_other, code.removePrefix("router_fault_"))
    code.startsWith("router_http_") -> stringResource(R.string.router_http, code.removePrefix("router_http_"))
    else -> errorText(code)
}

@Composable
private fun RouterHint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Blocks(blocks: List<RouterBlock>) {
    blocks.forEach { b ->
        b.title?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        b.rows.forEach { (k, v) -> KeyValue(stringResource(k.label()), v) }
    }
}

@Composable
private fun FritzSectionCard(c: FritzController, s: FritzSection, title: String, sensitive: Boolean = false, content: @Composable (FritzResult) -> Unit) {
    val result = c.results[s]
    val busy = c.loading == s
    SectionCard(title) {
        if (sensitive) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Inner), verticalAlignment = Alignment.CenterVertically) {
            Icon(NodusIcons.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.fritz_private), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Gap), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { c.load(s) }, enabled = !busy) {
                Text(stringResource(if (result == null) (if (sensitive) R.string.fritz_show else R.string.fritz_load) else R.string.fritz_reload))
            }
            if (sensitive && result != null) OutlinedButton(onClick = { c.hide(s) }) { Text(stringResource(R.string.fritz_hide)) }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        when (result) {
            null -> Unit
            is FritzResult.Failed -> Text(routerErrorText(result.code), color = MaterialTheme.colorScheme.error)
            else -> content(result)
        }
    }
}

@Composable
fun FritzScreen(c: FritzController, net: NetworkSnapshot, onBack: () -> Unit) {
    // Prefill with the gateway once; the user can type another address.
    LaunchedEffect(net.gateway) { if (c.host.isBlank()) c.host = net.gateway.orEmpty() }
    ToolScaffold(stringResource(R.string.tool_fritz), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) {}
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
            OutlinedTextField(
                c.user, { c.user = it }, singleLine = true, label = { Text(stringResource(R.string.fritz_user)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                c.password, { c.password = it }, singleLine = true, label = { Text(stringResource(R.string.fritz_password)) },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.weight(1f),
            )
        }
        c.error?.let { Text(routerErrorText(it), color = MaterialTheme.colorScheme.error) }

        FritzSectionCard(c, FritzSection.DSL, stringResource(R.string.fritz_dsl)) { (it as? FritzResult.Blocks)?.let { r -> Blocks(r.blocks) } }
        FritzSectionCard(c, FritzSection.WAN, stringResource(R.string.fritz_wan)) { (it as? FritzResult.Blocks)?.let { r -> Blocks(r.blocks) } }
        FritzSectionCard(c, FritzSection.HOSTS, stringResource(R.string.fritz_hosts)) { r ->
            val hosts = (r as? FritzResult.Hosts)?.hosts ?: return@FritzSectionCard
            Text(stringResource(R.string.fritz_hosts_count, hosts.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            hosts.forEachIndexed { n, h ->
                if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(h.name.ifBlank { "-" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(stringResource(if (h.active) R.string.fritz_active else R.string.fritz_inactive), style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${h.ip} · ${h.mac}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (h.iface.isNotBlank()) Text(h.iface, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Button(onClick = { c.applyNames(net.profileKey) }, enabled = hosts.isNotEmpty()) { Text(stringResource(R.string.fritz_apply_names)) }
            c.applied?.let { Text(stringResource(R.string.fritz_applied, it)) }
        }
        FritzSectionCard(c, FritzSection.WLAN, stringResource(R.string.fritz_wlan)) { (it as? FritzResult.Blocks)?.let { r -> Blocks(r.blocks) } }
        FritzSectionCard(c, FritzSection.MESH, stringResource(R.string.fritz_mesh)) { r ->
            val root = (r as? FritzResult.Mesh)?.root
            if (root == null) Text(stringResource(R.string.mesh_empty)) else MeshTree(root, 0)
        }
        FritzSectionCard(c, FritzSection.CALLS, stringResource(R.string.fritz_calls), sensitive = true) { r ->
            val calls = (r as? FritzResult.Calls)?.calls ?: return@FritzSectionCard
            if (calls.isEmpty()) Text(stringResource(R.string.fritz_no_calls))
            calls.forEachIndexed { n, call ->
                if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val type = stringResource(when (call.type) {
                    CallType.IN -> R.string.call_in; CallType.OUT -> R.string.call_out
                    CallType.MISSED -> R.string.call_missed; CallType.OTHER -> R.string.call_other
                })
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(call.name?.let { "$it · ${call.number}" } ?: call.number.ifBlank { stringResource(R.string.call_unknown) }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(type, style = MaterialTheme.typography.labelMedium)
                    }
                    Text("${call.date} · ${call.duration}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            RouterHint(stringResource(R.string.fritz_calls_limit, Fritz.MAX_CALLS))
        }
        RouterHint(stringResource(R.string.fritz_hint))
    }
}

@Composable
fun IgdScreen(c: IgdController, gateway: String?, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_igd), onBack) {
        if (c.running) OutlinedButton(onClick = c::stop, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop)) }
        else Button(onClick = { c.start(gateway) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.igd_search)) }
        c.error?.let { Text(routerErrorText(it), color = MaterialTheme.colorScheme.error) }
        if (c.notFound) Text(stringResource(R.string.igd_not_found))
        val i = c.info
        if (i != null) {
            SectionCard(stringResource(R.string.igd_device)) {
                i.friendlyName?.let { KeyValue(stringResource(R.string.igd_name), it) }
                i.manufacturer?.let { KeyValue(stringResource(R.string.igd_manufacturer), it) }
                i.model?.let { KeyValue(stringResource(R.string.igd_model), it) }
                Text(i.location, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (i.serviceType != null) SectionCard(stringResource(R.string.igd_wan)) {
                KeyValue(stringResource(R.string.rf_service), i.serviceType)
                i.externalIp?.let { KeyValue(stringResource(R.string.rf_external_ip), it.ifBlank { "-" }) }
                i.status?.let { KeyValue(stringResource(R.string.rf_status), it) }
                Fritz.duration(i.uptime)?.let { KeyValue(stringResource(R.string.rf_uptime), it) }
                i.lastError?.takeIf { it != "ERROR_NONE" }?.let { KeyValue(stringResource(R.string.igd_last_error), it) }
            }
            if (i.mappings.isNotEmpty() || i.mappingsDone) SectionCard(stringResource(R.string.igd_mappings, i.mappings.size)) {
                if (i.mappings.isEmpty()) Text(stringResource(R.string.igd_no_mappings))
                i.mappings.forEachIndexed { n, m ->
                    if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(m.description.ifBlank { "-" }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(stringResource(if (m.enabled) R.string.igd_enabled else R.string.igd_disabled), style = MaterialTheme.typography.labelMedium)
                        }
                        Text("${m.protocol} ${m.externalPort} → ${m.internalClient}:${m.internalPort}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        if (m.remoteHost.isNotBlank() || m.lease > 0) Text(
                            listOfNotNull(m.remoteHost.takeIf { it.isNotBlank() }, m.lease.takeIf { it > 0 }?.let { stringResource(R.string.igd_lease, it) }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        RouterHint(stringResource(R.string.igd_hint))
    }
}

/** One node of the mesh tree, indented by depth; link facts in one line, every warning as an icon plus a sentence. */
@Composable
private fun MeshTree(e: MeshEntry, depth: Int) {
    val role = when (e.role) { MeshRole.MASTER -> R.string.mesh_role_master; MeshRole.SLAVE -> R.string.mesh_role_slave; MeshRole.CLIENT -> R.string.mesh_role_client }
    Column(Modifier.padding(start = (depth * 16).dp, top = Spacing.Inner)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                e.name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (e.role == MeshRole.CLIENT) FontWeight.Normal else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(stringResource(role), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        e.link?.let { l ->
            val rate = if (l.rxKbit != null && l.txKbit != null) "${Fritz.rate(l.rxKbit)} / ${Fritz.rate(l.txKbit)}" else Fritz.rate(l.rateKbit)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                Text(
                    listOfNotNull(l.type, l.band?.label, rate).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false),
                )
                l.signalDbm?.let { QualityLabel(QualityScale.wifiRssi(it), "$it dBm", compact = true) }
            }
        }
        e.warnings.forEach { w ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
                Icon(NodusIcons.Warning, null, Modifier.size(16.dp), tint = NodusLux.extended.warning)
                Text(
                    stringResource(when (w) {
                        MeshWarning.BACKHAUL_24 -> R.string.mesh_w_24
                        MeshWarning.BACKHAUL_SLOW -> R.string.mesh_w_slow
                        MeshWarning.SIGNAL_WEAK -> R.string.mesh_w_signal
                        MeshWarning.ON_WEAK_NODE -> R.string.mesh_w_node
                    }),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    e.children.forEach { MeshTree(it, depth + 1) }
}
