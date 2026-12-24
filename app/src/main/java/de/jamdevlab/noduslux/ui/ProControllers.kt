package de.jamdevlab.noduslux.ui

import kotlinx.coroutines.isActive
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.HostPort
import de.jamdevlab.noduslux.core.HttpAuthType
import de.jamdevlab.noduslux.core.HttpBodyType
import de.jamdevlab.noduslux.core.HttpRequestSpec
import de.jamdevlab.noduslux.core.HttpRequests
import de.jamdevlab.noduslux.core.HttpResult
import de.jamdevlab.noduslux.core.KeyValueRow
import de.jamdevlab.noduslux.core.MdnsService
import de.jamdevlab.noduslux.core.MdnsTypes
import de.jamdevlab.noduslux.core.MtuSearch
import de.jamdevlab.noduslux.core.Ssdp
import de.jamdevlab.noduslux.core.SsdpDevice
import de.jamdevlab.noduslux.core.TcpPayload
import de.jamdevlab.noduslux.core.TlsInfo
import de.jamdevlab.noduslux.core.isValidHost
import de.jamdevlab.noduslux.net.MdnsBrowser
import de.jamdevlab.noduslux.net.ProProbes
import de.jamdevlab.noduslux.net.SsdpSearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.UnknownHostException

/** Error code for [errorText]: known codes are translated, anything else is shown as the system message. */
private fun Throwable.code(): String = if (this is UnknownHostException) "unknown_host" else message ?: javaClass.simpleName

/** Shared start/stop handling: a new run replaces the old one, [stop] cancels it. */
abstract class JobController(protected val scope: CoroutineScope) : Stoppable {
    var running by mutableStateOf(false)
        protected set
    var error by mutableStateOf<String?>(null)
    private var job: Job? = null

    protected fun begin(block: suspend () -> Unit) {
        stop()
        error = null; running = true
        job = scope.launch {
            try { block() } catch (e: java.io.IOException) { error = e.code() } catch (e: SecurityException) { error = e.code() }
            finally { if (isActive) running = false } // after stop() a new run may already own the flag
        }
    }

    override fun stop() { job?.cancel(); job = null; running = false }
}

class MtuController(scope: CoroutineScope) : JobController(scope) {
    var host by mutableStateOf("")
    var current by mutableIntStateOf(0)
    var probes by mutableIntStateOf(0)
    /** null until the search has finished; 0 when the host did not answer at all. */
    var mtu by mutableStateOf<Int?>(null)

    fun start() {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        mtu = null; probes = 0
        begin {
            val search = MtuSearch()
            while (true) {
                val size = search.next() ?: break
                current = size
                search.report(size, ProProbes.pingDontFragment(target, size))
                probes = search.probes
            }
            mtu = search.mtu ?: 0
        }
    }
}

class TlsController(scope: CoroutineScope) : JobController(scope) {
    var target by mutableStateOf("")
    var info by mutableStateOf<TlsInfo?>(null)

    fun start() {
        val (host, port) = HostPort.parse(target, 443) ?: run { error = "invalid_host"; return }
        info = null
        begin {
            try { info = ProProbes.tls(host, port) }
            catch (e: javax.net.ssl.SSLException) { error = e.code() }
            catch (e: java.security.GeneralSecurityException) { error = e.code() }
        }
    }
}

enum class HttpSection { PARAMS, HEADERS, BODY, AUTH, OPTIONS }

/** Request editor state. Credentials stay in memory only: nothing here is written anywhere. */
class HttpController(scope: CoroutineScope) : JobController(scope) {
    var url by mutableStateOf("")
        private set
    var method by mutableStateOf("GET")
    var params by mutableStateOf<List<KeyValueRow>>(emptyList())
        private set
    var headers by mutableStateOf<List<KeyValueRow>>(emptyList())
    var bodyType by mutableStateOf(HttpBodyType.NONE)
    var body by mutableStateOf("")
    var form by mutableStateOf<List<KeyValueRow>>(emptyList())
    var auth by mutableStateOf(HttpAuthType.NONE)
    var user by mutableStateOf("")
    var password by mutableStateOf("")
    var token by mutableStateOf("")
    var follow by mutableStateOf(false)
    var timeout by mutableStateOf("10")
    /** Open request sections. */
    var open by mutableStateOf<Set<HttpSection>>(emptySet())
    var headersOpen by mutableStateOf(false)
    var result by mutableStateOf<HttpResult?>(null)

    /** Typing in the URL field replaces the enabled params; disabled rows stay. */
    fun onUrl(text: String) {
        url = text
        params = HttpRequests.parseQuery(text) + params.filter { !it.enabled }
    }

    /** Editing a param rewrites the query part of the URL. */
    fun onParams(rows: List<KeyValueRow>) {
        params = rows
        url = HttpRequests.withQuery(url, rows)
    }

    fun toggle(s: HttpSection) { open = if (s in open) open - s else open + s }

    private fun spec() = HttpRequestSpec(
        method, url, headers, bodyType, body, form, auth, user, password, token, follow,
        timeout.toIntOrNull()?.coerceIn(1, 120) ?: 10,
    )

    fun start() {
        val s = spec()
        val request = HttpRequests.build(s) ?: run { error = "invalid_url"; return }
        result = null
        begin { result = ProProbes.http(request, s.followRedirects, s.timeoutSec * 1000) }
    }
}

class MdnsController(scope: CoroutineScope, private val browser: MdnsBrowser) : JobController(scope) {
    var services by mutableStateOf<List<MdnsService>>(emptyList())

    fun start() {
        services = emptyList()
        begin {
            // Diagnosis, not monitoring: the search ends by itself after 30 seconds.
            withTimeoutOrNull(30_000) {
                browser.discover().collect { s ->
                    services = (services.filterNot { it.name == s.name && it.type == s.type } + s)
                        .sortedWith(compareBy({ MdnsTypes.label(it.type) }, { it.name.lowercase() }))
                }
            }
        }
    }
}

class SsdpController(scope: CoroutineScope, private val search: SsdpSearch) : JobController(scope) {
    var devices by mutableStateOf<List<SsdpDevice>>(emptyList())

    fun start() {
        devices = emptyList()
        begin {
            val replies = mutableListOf<Pair<String, String>>()
            search.search().collect { replies += it; devices = Ssdp.group(replies) }
        }
    }
}

class TcpController(scope: CoroutineScope) : JobController(scope) {
    var host by mutableStateOf("")
    var port by mutableStateOf("80")
    var udp by mutableStateOf(false)
    var payload by mutableStateOf("")
    var crlf by mutableStateOf(true)
    /** Printable response text and the time in ms; null before the first send. */
    var response by mutableStateOf<Pair<String, Long>?>(null)

    fun send() {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        val p = port.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: run { error = "invalid_port"; return }
        val bytes = TcpPayload.encode(payload, crlf)
        response = null
        begin {
            val t0 = System.nanoTime()
            val reply = if (udp) ProProbes.udpExchange(target, p, bytes) else ProProbes.tcpExchange(target, p, bytes)
            response = TcpPayload.printable(reply) to (System.nanoTime() - t0) / 1_000_000
        }
    }
}
