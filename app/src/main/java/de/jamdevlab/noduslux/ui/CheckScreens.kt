package de.jamdevlab.noduslux.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.Captive
import de.jamdevlab.noduslux.core.CaptiveState
import de.jamdevlab.noduslux.core.DnsLeak
import de.jamdevlab.noduslux.core.Ipv6Check
import de.jamdevlab.noduslux.core.LeakHost
import de.jamdevlab.noduslux.core.LeakVerdict
import de.jamdevlab.noduslux.core.Quality
import de.jamdevlab.noduslux.core.QualityScale
import de.jamdevlab.noduslux.core.V6Config
import de.jamdevlab.noduslux.core.V6Scope
import de.jamdevlab.noduslux.core.V6Verdict
import de.jamdevlab.noduslux.ui.theme.NodusLux
import java.util.Locale

// Small helpers: the ones in the other screen files are private to those files.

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
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ErrorLine(code: String?) {
    code?.let { Text(if (it.contains("timed out", ignoreCase = true)) stringResource(R.string.error_timeout) else if (it == "bad_answer") stringResource(R.string.chk_bad_answer) else errorText(it), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun Field(label: String, value: String, mono: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontFamily = if (mono) FontFamily.Monospace else null)
    }
}

/** The verdict as icon plus sentence: the sentence carries the meaning, the color only supports it. */
@Composable
private fun Verdict(quality: Quality, text: String) {
    val color = when (quality) {
        Quality.GOOD -> MaterialTheme.colorScheme.primary
        Quality.FAIR -> NodusLux.extended.warning
        Quality.POOR -> MaterialTheme.colorScheme.error
        Quality.UNKNOWN -> MaterialTheme.colorScheme.outline
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(qualityIcon(quality), null, tint = color, modifier = Modifier.size(24.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = color)
    }
}

@Composable
private fun yesNo(v: Boolean) = stringResource(if (v) R.string.chk_yes else R.string.chk_no)

@Composable
fun Ipv6Screen(c: Ipv6Controller, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_ipv6), onBack) {
        Hint(stringResource(R.string.v6_notice))
        RunRow(c.running, stringResource(R.string.chk_check), c::start, c::stop)
        ErrorLine(c.error)
        val info = c.info
        val reach = c.reach
        if (info != null && reach != null) {
            val verdict = Ipv6Check.verdict(info.addresses, reach.connected)
            Verdict(
                when (verdict) { V6Verdict.WORKS -> Quality.GOOD; V6Verdict.LOCAL_ONLY -> Quality.FAIR; V6Verdict.OFF -> Quality.UNKNOWN },
                stringResource(when (verdict) { V6Verdict.WORKS -> R.string.v6_works; V6Verdict.LOCAL_ONLY -> R.string.v6_local; V6Verdict.OFF -> R.string.v6_off }),
            )
        }
        if (info != null) {
            if (info.vpn) Hint(stringResource(R.string.v6_vpn_note))
            SectionCard(stringResource(R.string.v6_addresses)) {
                if (info.addresses.isEmpty()) Text(stringResource(R.string.v6_none))
                info.addresses.forEach { a ->
                    val scope = stringResource(when (a.scope) { V6Scope.GLOBAL -> R.string.v6_global; V6Scope.ULA -> R.string.v6_ula; V6Scope.LINK_LOCAL -> R.string.v6_link; V6Scope.OTHER -> R.string.v6_other })
                    val flags = listOfNotNull(scope, if (a.temporary == true) stringResource(R.string.v6_temporary) else null, if (a.eui64) "EUI-64" else null)
                    Field("${flags.joinToString(" · ")} · /${a.prefix}", a.address, mono = true)
                }
            }
            SectionCard(stringResource(R.string.v6_setup)) {
                Field(
                    stringResource(R.string.v6_config_guess),
                    stringResource(when (Ipv6Check.guessConfig(info.addresses)) { V6Config.SLAAC -> R.string.v6_slaac; V6Config.DHCPV6 -> R.string.v6_dhcp; V6Config.UNKNOWN -> R.string.v6_unknown }),
                )
                Field(stringResource(R.string.v6_default_route), yesNo(info.defaultRoute))
                Field(stringResource(R.string.v6_dns), info.dns.joinToString("\n").ifEmpty { "–" }, mono = true)
                Hint(stringResource(R.string.v6_guess_note))
            }
        }
        if (reach != null) SectionCard(stringResource(R.string.v6_reach)) {
            Field(stringResource(R.string.v6_connect), if (reach.connected) stringResource(R.string.v6_connect_ok, String.format(Locale.getDefault(), "%.0f", reach.connectMs ?: 0.0)) else stringResource(R.string.v6_connect_fail))
            reach.publicIp?.let { Field(stringResource(R.string.v6_public), it, mono = true) }
        }
    }
}

@Composable
fun CaptiveScreen(c: CaptiveController, onBack: () -> Unit) {
    val context = LocalContext.current
    ToolScaffold(stringResource(R.string.tool_captive), onBack) {
        Hint(stringResource(R.string.cap_notice))
        RunRow(c.running, stringResource(R.string.chk_check), c::start, c::stop)
        ErrorLine(c.error)
        val http = c.http
        if (http != null) {
            val state = Captive.state(http.code, c.system?.captivePortal == true)
            Verdict(
                when (state) { CaptiveState.OPEN -> Quality.GOOD; CaptiveState.PORTAL -> Quality.FAIR; CaptiveState.NO_ANSWER -> Quality.POOR },
                stringResource(when (state) { CaptiveState.OPEN -> R.string.cap_open; CaptiveState.PORTAL -> R.string.cap_portal; CaptiveState.NO_ANSWER -> R.string.cap_none }),
            )
            SectionCard(stringResource(R.string.cap_details)) {
                Field(stringResource(R.string.cap_http), http.code?.let { "HTTP $it" } ?: stringResource(R.string.cap_no_answer))
                c.system?.let {
                    Field(stringResource(R.string.cap_android_portal), yesNo(it.captivePortal))
                    Field(stringResource(R.string.cap_android_validated), yesNo(it.validated))
                }
                val target = Captive.redirect(http.code, http.location)
                target?.let { Field(stringResource(R.string.cap_redirect), it, mono = true) }
                if (state == CaptiveState.PORTAL) {
                    // Without a redirect the plain-HTTP probe URL is what makes the portal show its login page.
                    OutlinedButton(
                        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, (target ?: Captive.PROBE_URL).toUri())) } },
                        Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.cap_open_login)) }
                }
            }
        }
    }
}

@Composable
private fun LeakHostField(label: String, h: LeakHost) {
    val extra = listOfNotNull(h.asn?.let { "AS$it" }, h.org, h.country?.let { "($it)" }).joinToString(" ")
    Field(label, if (extra.isEmpty()) h.ip else "${h.ip}\n$extra", mono = true)
}

@Composable
fun DnsLeakScreen(c: DnsLeakController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_dnsleak), onBack) {
        Hint(stringResource(R.string.leak_notice, DnsLeak.DOMAIN))
        RunRow(c.running, stringResource(R.string.chk_check), c::start, c::stop, if (c.running) stringResource(R.string.leak_progress, c.resolved, DnsLeak.LOOKUPS) else "")
        ErrorLine(c.error)
        val cfg = c.config
        val report = c.report
        if (report != null && cfg != null) {
            val v = DnsLeak.verdict(report, cfg.vpnActive)
            Verdict(
                when (v) { LeakVerdict.NONE -> Quality.UNKNOWN; LeakVerdict.VPN_OTHER -> Quality.FAIR; else -> Quality.GOOD },
                stringResource(when (v) {
                    LeakVerdict.NONE -> R.string.leak_none
                    LeakVerdict.VPN_MATCH -> R.string.leak_vpn_match
                    LeakVerdict.VPN_OTHER -> R.string.leak_vpn_other
                    LeakVerdict.ISP -> R.string.leak_isp
                    LeakVerdict.OTHER -> R.string.leak_other
                }),
            )
        }
        if (cfg != null) SectionCard(stringResource(R.string.leak_configured)) {
            Field(stringResource(R.string.leak_network), cfg.network.joinToString("\n").ifEmpty { "–" }, mono = true)
            if (cfg.vpnActive) Field(stringResource(R.string.leak_vpn), cfg.vpn.joinToString("\n").ifEmpty { "–" }, mono = true)
            cfg.privateDns?.let { Field(stringResource(R.string.leak_private), it, mono = true) }
        }
        if (report != null) {
            SectionCard(stringResource(R.string.leak_seen)) {
                if (report.resolvers.isEmpty()) Text(stringResource(R.string.leak_no_resolvers))
                report.resolvers.forEachIndexed { i, h -> LeakHostField(stringResource(R.string.leak_resolver, i + 1), h) }
            }
            report.client?.let { SectionCard(stringResource(R.string.leak_exit)) { LeakHostField(stringResource(R.string.leak_exit_label), it) } }
            Hint(stringResource(R.string.leak_best_effort))
        }
    }
}

@Composable
fun NtpScreen(c: NtpController, onBack: () -> Unit) {
    ToolScaffold(stringResource(R.string.tool_ntp), onBack) {
        Hint(stringResource(R.string.ntp_notice))
        RunRow(c.running, stringResource(R.string.chk_check), c::start, c::stop, if (c.running) stringResource(R.string.ntp_progress, c.rows.size + 1, NtpController.SERVERS.size) else "")
        ErrorLine(c.error)
        c.rows.forEach { row ->
            SectionCard(row.server) {
                val r = row.result
                if (r == null) Verdict(Quality.POOR, stringResource(R.string.ntp_no_answer))
                else {
                    val off = String.format(Locale.getDefault(), "%+.0f ms", r.offsetMs)
                    QualityLabel(QualityScale.clockOffsetMs(kotlin.math.abs(r.offsetMs)), "${stringResource(R.string.ntp_offset)} $off")
                    KeyValue(stringResource(R.string.ntp_delay), String.format(Locale.getDefault(), "%.0f ms", r.delayMs))
                    KeyValue(stringResource(R.string.ntp_stratum), r.stratum.toString())
                    Hint(stringResource(if (r.offsetMs > 0) R.string.ntp_behind else R.string.ntp_ahead))
                }
            }
        }
        if (c.rows.isNotEmpty()) Hint(stringResource(R.string.ntp_hint))
    }
}
