package de.jamdevlab.noduslux.ui

import androidx.compose.animation.animateContentSize
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.PasswordVisualTransformation
import de.jamdevlab.noduslux.core.HttpAuthType
import de.jamdevlab.noduslux.core.HttpBodyType
import de.jamdevlab.noduslux.core.HttpRequests
import de.jamdevlab.noduslux.core.HttpResult
import de.jamdevlab.noduslux.core.JsonPretty
import de.jamdevlab.noduslux.core.KeyValueRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.ui.theme.Spacing
import de.jamdevlab.noduslux.core.CertMath
import de.jamdevlab.noduslux.core.HttpTarget
import de.jamdevlab.noduslux.core.MdnsTypes
import java.text.DateFormat
import java.util.Date

@Composable
private fun RunRow(running: Boolean, label: String, onStart: () -> Unit, onStop: () -> Unit, status: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (running) OutlinedButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        else Button(onClick = onStart) { Text(label) }
        Spacer(Modifier.width(12.dp))
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ErrorMessage(code: String?) {
    code?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Label above the value: long values (cipher names, URLs) get the full width. */
@Composable
private fun Field(label: String, value: String, maxLines: Int = 2, mono: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value, style = if (mono) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            fontFamily = if (mono) FontFamily.Monospace else null,
        )
    }
}

@Composable
private fun Mono(text: String) = SelectionContainer {
    Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
}

@Composable
fun MtuScreen(c: MtuController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_mtu), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) { c.start() }
        RunRow(c.running, stringResource(R.string.start), c::start, c::stop, if (c.running) stringResource(R.string.mtu_probing, c.current) else "")
        ErrorMessage(c.error)
        c.mtu?.let { mtu ->
            SectionCard(stringResource(R.string.mtu_result)) {
                if (mtu == 0) Text(stringResource(R.string.mtu_none))
                else {
                    Text("$mtu", style = MaterialTheme.typography.displaySmall)
                    KeyValue(stringResource(R.string.mtu_probes), "${c.probes}")
                }
            }
        }
        Hint(stringResource(R.string.mtu_hint))
    }
}

@Composable
fun TlsScreen(c: TlsController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_tls), onBack) {
        HostField(c.target, { c.target = it }, stringResource(R.string.tls_target_hint)) { c.start() }
        RunRow(c.running, stringResource(R.string.start), c::start, c::stop)
        ErrorMessage(c.error)
        c.info?.let { i ->
            val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
            val days = CertMath.daysLeft(i.notAfter, System.currentTimeMillis())
            SectionCard(stringResource(R.string.tls_connection)) {
                Field(stringResource(R.string.tls_protocol), i.protocol)
                Field(stringResource(R.string.tls_cipher), i.cipher)
            }
            SectionCard(stringResource(R.string.tls_certificate)) {
                i.subject?.let { Field(stringResource(R.string.tls_subject), it, maxLines = 1) }
                i.issuer?.let { Field(stringResource(R.string.tls_issuer), it, maxLines = 1) }
                Field(stringResource(R.string.tls_valid_from), date.format(Date(i.notBefore)))
                Field(stringResource(R.string.tls_valid_to), date.format(Date(i.notAfter)))
                QualityLabel(
                    CertMath.quality(days),
                    if (days >= 0) stringResource(R.string.tls_days_left, days) else stringResource(R.string.tls_expired, -days),
                )
                if (i.names.isNotEmpty()) Field(stringResource(R.string.tls_names), i.names.joinToString(", "), maxLines = 4)
                Field(stringResource(R.string.tls_chain), "${i.chainLength}")
            }
        }
    }
}

@Composable
fun HttpScreen(c: HttpController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_http), onBack) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HttpRequests.METHODS.forEach { m -> FilterChip(selected = c.method == m, onClick = { c.method = m }, label = { Text(m) }) }
        }
        HostField(c.url, c::onUrl, stringResource(R.string.http_url_hint)) { c.start() }
        val enabled = { rows: List<KeyValueRow> -> rows.count { it.enabled && it.key.isNotEmpty() } }

        Collapsible(HttpSection.PARAMS, c, R.string.http_params, enabled(c.params)) {
            KeyValueEditor(c.params, c::onParams, withToggle = true)
        }
        Collapsible(HttpSection.HEADERS, c, R.string.http_req_headers, enabled(c.headers)) {
            KeyValueEditor(c.headers, { c.headers = it }, withToggle = true)
        }
        Collapsible(HttpSection.BODY, c, R.string.http_req_body, null) {
            if (!HttpRequests.canHaveBody(c.method)) Hint(stringResource(R.string.http_body_no_method, c.method))
            Choice(
                listOf(HttpBodyType.NONE to R.string.http_body_none, HttpBodyType.RAW to R.string.http_body_raw, HttpBodyType.JSON to R.string.http_body_json, HttpBodyType.FORM to R.string.http_body_form),
                c.bodyType,
            ) { c.bodyType = it }
            when (c.bodyType) {
                HttpBodyType.NONE -> Unit
                HttpBodyType.RAW, HttpBodyType.JSON -> OutlinedTextField(
                    c.body, { c.body = it }, label = { Text(stringResource(R.string.http_body)) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                HttpBodyType.FORM -> KeyValueEditor(c.form, { c.form = it }, withToggle = true)
            }
            HttpRequests.contentType(c.bodyType)?.let { Hint(stringResource(R.string.http_content_type, it)) }
        }
        Collapsible(HttpSection.AUTH, c, R.string.http_auth, null) {
            Choice(
                listOf(HttpAuthType.NONE to R.string.http_auth_none, HttpAuthType.BASIC to R.string.http_auth_basic, HttpAuthType.BEARER to R.string.http_auth_bearer),
                c.auth,
            ) { c.auth = it }
            when (c.auth) {
                HttpAuthType.NONE -> Unit
                HttpAuthType.BASIC -> {
                    OutlinedTextField(c.user, { c.user = it }, singleLine = true, label = { Text(stringResource(R.string.mqtt_user)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        c.password, { c.password = it }, singleLine = true, label = { Text(stringResource(R.string.mqtt_password)) },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                HttpAuthType.BEARER -> OutlinedTextField(
                    c.token, { c.token = it }, singleLine = true, label = { Text(stringResource(R.string.http_token)) },
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (c.auth != HttpAuthType.NONE) Hint(stringResource(R.string.http_auth_hint))
        }
        Collapsible(HttpSection.OPTIONS, c, R.string.http_options, null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.http_follow), Modifier.weight(1f))
                Switch(checked = c.follow, onCheckedChange = { c.follow = it })
            }
            OutlinedTextField(
                c.timeout, { c.timeout = it.filter(Char::isDigit).take(3) }, singleLine = true, label = { Text(stringResource(R.string.http_timeout)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
        }

        RunRow(c.running, stringResource(R.string.http_send), c::start, c::stop)
        ErrorMessage(c.error)
        c.result?.let { ResponseView(it, c) }
    }
}

/** Section header (48 dp, chevron, number of filled rows) that opens or closes its content. */
@Composable
private fun Collapsible(section: HttpSection, c: HttpController, title: Int, count: Int?, content: @Composable () -> Unit) {
    val open = section in c.open
    val state = stringResource(if (open) R.string.mqtt_expanded else R.string.mqtt_collapsed)
    OutlinedCard(shape = RoundedCornerShape(18.dp), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(horizontal = Spacing.Card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { c.toggle(section) }.semantics { stateDescription = state },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
                if (count != null && count > 0) Text("$count", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
                Icon(if (open) NodusIcons.Up else NodusIcons.Down, null)
            }
            if (open) { content(); Spacer(Modifier.height(6.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(selected = selected == value, onClick = { onSelect(value) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

/** Editable key/value rows with an on/off checkbox, a remove button and an add button (all 48 dp). */
@Composable
private fun KeyValueEditor(rows: List<KeyValueRow>, onChange: (List<KeyValueRow>) -> Unit, withToggle: Boolean) {
    val enabledLabel = stringResource(R.string.http_row_enabled)
    rows.forEachIndexed { i, r ->
        fun set(new: KeyValueRow) = onChange(rows.mapIndexed { j, old -> if (j == i) new else old })
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (withToggle) Checkbox(r.enabled, { set(r.copy(enabled = it)) }, Modifier.semantics { contentDescription = enabledLabel })
            OutlinedTextField(r.key, { set(r.copy(key = it)) }, singleLine = true, placeholder = { Text(stringResource(R.string.http_key)) }, modifier = Modifier.weight(0.4f))
            Spacer(Modifier.width(6.dp))
            OutlinedTextField(r.value, { set(r.copy(value = it)) }, singleLine = true, placeholder = { Text(stringResource(R.string.http_value)) }, modifier = Modifier.weight(0.6f))
            IconButton(onClick = { onChange(rows.filterIndexed { j, _ -> j != i }) }) { Icon(NodusIcons.Close, stringResource(R.string.http_remove_row)) }
        }
    }
    TextButton(onClick = { onChange(rows + KeyValueRow()) }) { Text(stringResource(R.string.http_add_row)) }
}

@Composable
private fun ResponseView(r: HttpResult, c: HttpController) {
    val context = LocalContext.current
    val unit = stringResource(R.string.http_bytes)
    SectionCard(stringResource(R.string.http_response)) {
        QualityLabel(HttpTarget.quality(r.code), "${r.code} ${r.message}".trim())
        KeyValue(stringResource(R.string.http_ttfb), "${r.ttfbMs} ms")
        KeyValue(stringResource(R.string.http_total), "${r.totalMs} ms")
        KeyValue(stringResource(R.string.http_size), "%,d %s".format(r.sizeBytes, unit))
    }
    OutlinedCard(shape = RoundedCornerShape(18.dp), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(horizontal = Spacing.Card)) {
            val state = stringResource(if (c.headersOpen) R.string.mqtt_expanded else R.string.mqtt_collapsed)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { c.headersOpen = !c.headersOpen }.semantics { stateDescription = state },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${stringResource(R.string.http_headers)} (${r.headers.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
                Icon(if (c.headersOpen) NodusIcons.Up else NodusIcons.Down, null)
            }
            if (c.headersOpen) Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                r.headers.forEachIndexed { n, (k, v) ->
                    if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Field(k, v, mono = true)
                }
            }
        }
    }
    r.body?.let { body ->
        val pretty = remember(body) { JsonPretty.pretty(body) }
        val shown = (pretty ?: body).let { if (it.length > SHOW_CHARS) it.take(SHOW_CHARS) else it }
        SectionCard(stringResource(R.string.http_body)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (pretty != null) R.string.http_json_pretty else R.string.http_raw), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("HTTP", body)) }) {
                    Icon(NodusIcons.Copy, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.http_copy))
                }
            }
            Mono(shown.ifEmpty { "–" })
            if (shown.length < (pretty ?: body).length || r.truncated) Hint(stringResource(R.string.http_truncated))
        }
    }
}

private const val SHOW_CHARS = 20_000

@Composable
fun MdnsScreen(c: MdnsController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_mdns), onBack) {
        RunRow(c.running, stringResource(R.string.start), c::start, c::stop, searchState(c.running, c.services.size))
        ErrorMessage(c.error)
        c.services.groupBy { it.type }.forEach { (type, list) ->
            SectionCard(MdnsTypes.label(type)) {
                list.forEachIndexed { n, s ->
                    if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column {
                        Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (s.host != null) "${s.host}:${s.port}" else stringResource(R.string.mdns_unresolved),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = if (s.host != null) FontFamily.Monospace else null,
                        )
                    }
                }
            }
        }
        Hint(stringResource(R.string.mdns_hint))
    }
}

@Composable
private fun searchState(running: Boolean, count: Int) =
    if (running) stringResource(R.string.search_running, count) else if (count > 0) stringResource(R.string.found_count, count) else ""

@Composable
fun SsdpScreen(c: SsdpController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_ssdp), onBack) {
        RunRow(c.running, stringResource(R.string.start), c::start, c::stop, searchState(c.running, c.devices.size))
        ErrorMessage(c.error)
        c.devices.forEach { d ->
            SectionCard(d.ip) {
                d.server?.let { Field(stringResource(R.string.ssdp_server), it, maxLines = 2) }
                Field(stringResource(R.string.ssdp_types), d.types.joinToString("\n").ifEmpty { "–" }, maxLines = 4)
            }
        }
        Hint(stringResource(R.string.ssdp_hint))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TcpScreen(c: TcpController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_tcp), onBack) {
        HostField(c.host, { c.host = it }, stringResource(R.string.host_hint)) { c.send() }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = c.port, onValueChange = { c.port = it.filter(Char::isDigit).take(5) }, singleLine = true,
                label = { Text(stringResource(R.string.tcp_port)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                listOf("TCP", "UDP").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = c.udp == (i == 1), onClick = { c.udp = i == 1 },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(label) }
                }
            }
        }
        OutlinedTextField(
            value = c.payload, onValueChange = { c.payload = it },
            label = { Text(stringResource(R.string.tcp_payload)) },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            minLines = 2, modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tcp_crlf), Modifier.weight(1f))
            Switch(checked = c.crlf, onCheckedChange = { c.crlf = it })
        }
        RunRow(c.running, stringResource(R.string.tcp_send), c::send, c::stop)
        ErrorMessage(c.error)
        c.response?.let { (text, ms) ->
            SectionCard(stringResource(R.string.tcp_response)) {
                if (text.isEmpty()) Text(stringResource(R.string.tcp_empty)) else Mono(text)
                KeyValue(stringResource(R.string.tcp_time), "$ms ms")
            }
        }
    }
}
