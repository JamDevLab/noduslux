package de.jamdevlab.noduslux.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import de.jamdevlab.noduslux.core.DeviceProfile
import de.jamdevlab.noduslux.core.ProbeField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import de.jamdevlab.noduslux.core.DeviceList
import de.jamdevlab.noduslux.core.DeviceServices
import de.jamdevlab.noduslux.core.DeviceType
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Ports
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.net.NetworkSnapshot
import de.jamdevlab.noduslux.ui.theme.NodusLux
import de.jamdevlab.noduslux.ui.theme.Spacing
import java.text.DateFormat
import java.util.Date

private val WEB_PORTS = listOf(443 to "https", 80 to "http", 8443 to "https", 8080 to "http")

/** One device from the scan with its tools one tap away, as in Fing: ping, ports, route, name, WoL. */
@Composable
fun DeviceScreen(ip: String, scan: ScanController, net: NetworkSnapshot, open: (Screen) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = scan.devices.firstOrNull { it.device.ip == ip }
    val name = view?.device?.displayName ?: stringResource(if (ip == net.ipv4) R.string.scan_this_device_name else R.string.scan_unknown)
    val ports = view?.device?.openPorts.orEmpty()
    val type = view?.let { DeviceList.typeOf(it.device, net.gateway, net.ipv4) } ?: if (ip == net.gateway) DeviceType.ROUTER else DeviceType.UNKNOWN
    val vendor = vendorOf(view?.device?.mac)
    var editing by rememberSaveable { mutableStateOf(false) }
    // Opening the page is the user's action: look for this host's names and services once.
    LaunchedEffect(ip) { scan.discover(ip) }
    ToolScaffold(stringResource(R.string.device_title), onBack) {
        OutlinedCard(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(Spacing.Card), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(48.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(DeviceIcons.of(type), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tags = listOfNotNull(
                        ip,
                        type.label().takeIf { type != DeviceType.UNKNOWN },
                        vendor,
                        stringResource(R.string.scan_gateway).takeIf { ip == net.gateway },
                        stringResource(R.string.scan_this_device).takeIf { ip == net.ipv4 },
                    )
                    Text(tags.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    view?.device?.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                    when {
                        view == null -> Unit
                        view.online -> {
                            val q = view.latencyMs?.let { QualityScale.latencyMs(it.toDouble()) } ?: Quality.GOOD
                            QualityLabel(q, listOfNotNull(stringResource(R.string.scan_online), view.latencyMs?.let { "$it ms" }).joinToString(" · "), compact = true)
                        }
                        else -> Text(
                            stringResource(R.string.scan_offline) + " · " + stringResource(R.string.scan_last_seen, ago(view.device.lastSeen)),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (view?.isNew == true) Surface(shape = RoundedCornerShape(6.dp), color = NodusLux.extended.warningContainer) {
                    Text(stringResource(R.string.scan_new), color = NodusLux.extended.onWarningContainer, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }

        val web = WEB_PORTS.firstOrNull { it.first in ports }
        val actions = buildList<Triple<ImageVector, String, () -> Unit>> {
            add(Triple(NodusIcons.Ping, stringResource(R.string.tool_ping)) { open(Screen.Tool(ToolId.PING, ip)) })
            add(Triple(NodusIcons.Ports, stringResource(R.string.tool_ports)) { open(Screen.Tool(ToolId.PORTS, ip)) })
            add(Triple(NodusIcons.Route, stringResource(R.string.tile_trace)) { open(Screen.Tool(ToolId.TRACE, ip)) })
            add(Triple(NodusIcons.Dns, stringResource(R.string.tile_name)) { open(Screen.Tool(ToolId.DNS, ip)) })
            add(Triple(NodusIcons.Wol, stringResource(R.string.tile_wol)) { open(Screen.Tool(ToolId.WOL)) })
            if (view != null) add(Triple(NodusIcons.Edit, stringResource(R.string.device_edit)) { editing = true })
            if (web != null) add(Triple(NodusIcons.Dns, stringResource(R.string.device_web)) {
                val port = if (web.first == 80 || web.first == 443) "" else ":${web.first}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "${web.second}://$ip$port".toUri())) }
            })
            add(Triple(NodusIcons.Copy, stringResource(R.string.device_copy)) {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("IP", ip))
            })
        }
        // Four per row, like the home tiles.
        actions.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (icon, label, action) -> Box(Modifier.weight(1f)) { TileBox(icon, label, onClick = action) } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        if (view != null) ServicesSection(ip, view.device.openPorts, scan, onOpen = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } })

        if (view != null) SectionCard(stringResource(R.string.device_details)) {
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            KeyValue(stringResource(R.string.device_first_seen), date.format(Date(view.device.firstSeen)))
            KeyValue(stringResource(R.string.device_last_seen), date.format(Date(view.device.lastSeen)))
            view.device.mac?.let { KeyValue(stringResource(R.string.device_mac), it) }
            vendor?.let { KeyValue(stringResource(R.string.device_vendor), it) }
            MoreDetails(ip, type, scan)
        }
        if (editing && view != null) EditDialog(view.device.userName.orEmpty(), view.device.kindOverride?.let(DeviceType::fromKey), view.device.note.orEmpty(), { editing = false }) { n, t, note -> scan.edit(ip, n, t, note); editing = false }
        Text(stringResource(R.string.device_mac_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun TraceScreen(c: TraceController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_trace), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) { c.start() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (c.running) OutlinedButton(onClick = c::stop) { Text(stringResource(R.string.stop)) }
            else Button(onClick = c::start) { Text(stringResource(R.string.start)) }
            Spacer(Modifier.width(12.dp))
            val state = when {
                c.running -> stringResource(R.string.trace_running, c.hops.size + 1)
                c.reached == true -> stringResource(R.string.trace_reached, c.hops.size)
                c.reached == false -> stringResource(R.string.trace_not_reached)
                else -> ""
            }
            Text(state, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        c.error?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error) }
        if (c.hops.isNotEmpty()) OutlinedCard(
            shape = RoundedCornerShape(Spacing.Corner),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            modifier = Modifier.fillMaxWidth(),
        ) {
            c.hops.forEachIndexed { i, h ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${h.ttl}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.ip ?: stringResource(R.string.trace_no_answer), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        h.name?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        h.asn?.let { Text(it.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    h.ms?.let { QualityLabel(QualityScale.latencyMs(it), formatMs(it), compact = true) }
                }
            }
        }
        val path = de.jamdevlab.noduslux.core.Cymru.path(c.hops.map { it.asn })
        if (path.isNotEmpty()) {
            Text(stringResource(R.string.trace_path, path.joinToString(" \u2192 ") { it.label }), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.trace_asn_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.trace_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatMs(ms: Double) = if (ms >= 10) "%.0f ms".format(ms) else "%.1f ms".format(ms)

/** One dialog for everything the user can change on a device: name, icon (type) and a note. */
@Composable
private fun EditDialog(name: String, type: DeviceType?, note: String, onDismiss: () -> Unit, onSave: (String, DeviceType?, String) -> Unit) {
    var n by rememberSaveable { mutableStateOf(name) }
    var kind by rememberSaveable { mutableStateOf(type?.key) }
    var text by rememberSaveable { mutableStateOf(note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.device_edit_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.Inner)) {
                OutlinedTextField(
                    value = n, onValueChange = { n = it.take(48) }, singleLine = true, label = { Text(stringResource(R.string.device_name)) },
                    supportingText = { Text(stringResource(R.string.device_rename_hint)) }, modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.device_icon), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // "Automatic" first, then all types; four per row.
                val choices = listOf<DeviceType?>(null) + DeviceType.entries
                choices.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { t ->
                            Box(Modifier.weight(1f)) { IconChoice(t, selected = t?.key == kind) { kind = t?.key } }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(DeviceProfile.NOTE_MAX) }, label = { Text(stringResource(R.string.device_note)) },
                    supportingText = { Text(stringResource(R.string.device_note_count, text.length, DeviceProfile.NOTE_MAX)) },
                    minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(n, DeviceType.fromKey(kind), text) }) { Text(stringResource(R.string.device_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** One cell of the icon grid; [type] null is "Automatic". Selection is also marked by a border, not by color alone. */
@Composable
private fun IconChoice(type: DeviceType?, selected: Boolean, onClick: () -> Unit) {
    val label = type?.label() ?: stringResource(R.string.device_type_auto)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 2.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (type == null) Text("A", style = MaterialTheme.typography.titleMedium, modifier = Modifier.size(22.dp), textAlign = TextAlign.Center)
            else Icon(DeviceIcons.of(type), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer.takeIf { selected } ?: MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** "Query more" button and its results grouped by source; runs only on tap. */
@Composable
private fun MoreDetails(ip: String, type: DeviceType, scan: ScanController) {
    val querying = scan.querying == ip
    val lines = scan.details[ip]
    OutlinedButton(onClick = { scan.query(ip, type) }, enabled = scan.querying == null, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(if (querying) R.string.device_query_running else R.string.device_query))
    }
    if (querying) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    if (lines != null && lines.isEmpty() && !querying) Text(stringResource(R.string.device_query_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    lines.orEmpty().groupBy { it.source }.forEach { (source, group) ->
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(source, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
        group.forEach { l ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(l.field.labelRes()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                Text(if (l.field == ProbeField.CERT_SELF_SIGNED) stringResource(R.string.probe_self_signed) else l.value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
            }
        }
    }
}

private fun ProbeField.labelRes() = when (this) {
    ProbeField.SERVER -> R.string.probe_server
    ProbeField.TITLE -> R.string.probe_title
    ProbeField.CERT_SUBJECT -> R.string.probe_cert_subject
    ProbeField.CERT_ISSUER -> R.string.probe_cert_issuer
    ProbeField.CERT_SELF_SIGNED -> R.string.probe_cert
    ProbeField.CERT_EXPIRES -> R.string.probe_cert_expires
    ProbeField.BANNER -> R.string.probe_banner
    ProbeField.SYS_DESCR -> R.string.probe_descr
    ProbeField.SYS_NAME -> R.string.device_name
    ProbeField.SYS_UPTIME -> R.string.probe_uptime
    ProbeField.SYS_CONTACT -> R.string.probe_contact
    ProbeField.SYS_LOCATION -> R.string.probe_location
    ProbeField.NAME -> R.string.device_name
    ProbeField.MODEL -> R.string.probe_model
    ProbeField.STATE -> R.string.probe_state
    ProbeField.SUPPLY -> R.string.probe_supply
    ProbeField.FIRMWARE -> R.string.probe_firmware
    ProbeField.MAC -> R.string.device_mac
    ProbeField.ID -> R.string.probe_id
    ProbeField.API -> R.string.probe_api
    ProbeField.BOARD -> R.string.probe_board
    ProbeField.PLATFORM -> R.string.probe_platform
    ProbeField.ROOM -> R.string.probe_room
}

/** "Services": mDNS services, UPnP info and open ports of the host; web services open in the browser. */
@Composable
private fun ServicesSection(ip: String, ports: List<Int>, scan: ScanController, onOpen: (String) -> Unit) {
    SectionCard(stringResource(R.string.device_services)) {
        val entries = DeviceServices.build(ip, ports, scan.info[ip])
        if (entries.isEmpty() && !scan.resolving) Text(stringResource(R.string.device_services_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        entries.forEachIndexed { i, e ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val open = stringResource(R.string.device_services_open, e.title)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .then(if (e.url != null) Modifier.clickable(onClickLabel = open, role = Role.Button) { onOpen(e.url) } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(e.title, style = MaterialTheme.typography.bodyLarge)
                    e.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                if (e.port > 0) Text(stringResource(R.string.device_services_port, e.port), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (e.url != null) Icon(NodusIcons.Dns, null, Modifier.padding(start = 8.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (scan.resolving) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.device_services_looking), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val scanning = scan.portScan == ip
        OutlinedButton(onClick = { scan.scanPorts(ip) }, enabled = !scanning, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (scanning) R.string.device_services_scanning else R.string.device_services_scan))
        }
    }
}
