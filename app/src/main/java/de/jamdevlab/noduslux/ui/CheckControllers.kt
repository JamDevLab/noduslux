package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.DnsLeak
import de.jamdevlab.noduslux.core.LeakReport
import de.jamdevlab.noduslux.core.NtpResult
import de.jamdevlab.noduslux.net.CaptiveFlags
import de.jamdevlab.noduslux.net.CaptiveHttp
import de.jamdevlab.noduslux.net.CheckProbes
import de.jamdevlab.noduslux.net.DnsConfig
import de.jamdevlab.noduslux.net.Ipv6Info
import de.jamdevlab.noduslux.net.V6Reach
import kotlinx.coroutines.CoroutineScope
import java.io.IOException

class Ipv6Controller(scope: CoroutineScope, private val read: () -> Ipv6Info = { Ipv6Info() }) : JobController(scope) {
    var info by mutableStateOf<Ipv6Info?>(null)
    var reach by mutableStateOf<V6Reach?>(null)

    fun start() {
        info = read(); reach = null
        begin { reach = CheckProbes.ipv6Reach() }
    }
}

class CaptiveController(scope: CoroutineScope, private val flags: () -> CaptiveFlags? = { null }) : JobController(scope) {
    var http by mutableStateOf<CaptiveHttp?>(null)
    var system by mutableStateOf<CaptiveFlags?>(null)

    fun start() {
        http = null; system = flags()
        begin { http = CheckProbes.captive() }
    }
}

class DnsLeakController(scope: CoroutineScope, private val read: () -> DnsConfig = { DnsConfig() }) : JobController(scope) {
    var config by mutableStateOf<DnsConfig?>(null)
    var report by mutableStateOf<LeakReport?>(null)
    var resolved by mutableIntStateOf(0)

    fun start() {
        config = read(); report = null; resolved = 0
        begin {
            val json = CheckProbes.dnsLeak(DnsLeak.newId()) { resolved++ }
            report = DnsLeak.parse(json) ?: throw IOException("bad_answer")
        }
    }
}

/** One server and its answer; [result] is null when it did not answer. */
data class NtpRow(val server: String, val result: NtpResult?)

class NtpController(scope: CoroutineScope) : JobController(scope) {
    var rows by mutableStateOf<List<NtpRow>>(emptyList())

    fun start() {
        rows = emptyList()
        begin { for (s in SERVERS) rows = rows + NtpRow(s, CheckProbes.ntp(s)) }
    }

    companion object { val SERVERS = listOf("pool.ntp.org", "time.cloudflare.com", "ptbtime1.ptb.de") }
}
