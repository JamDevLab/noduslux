package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.DigestSession
import de.jamdevlab.noduslux.core.Soap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Plain HTTP for TR-064 and UPnP-IGD on the local network. Errors surface as IOException with a code
 * ("router_auth", "router_timeout", "router_fault_606" ...) that the screens translate.
 * Nothing here logs request bodies or credentials.
 */
object RouterNet {
    private class Answer(val status: Int, val body: String, val www: String?)

    private fun once(method: String, url: String, body: String?, action: String?, authorization: String?): Answer {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 4_000; c.readTimeout = 8_000
            c.instanceFollowRedirects = false
            if (authorization != null) c.setRequestProperty("Authorization", authorization)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                c.setRequestProperty("SOAPACTION", "\"$action\"")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return Answer(code, text, c.getHeaderField("WWW-Authenticate"))
        } finally { c.disconnect() }
    }

    private suspend fun send(method: String, url: String, body: String?, action: String?, auth: DigestSession?): Answer = withContext(Dispatchers.IO) {
        try {
            val path = URL(url).file
            var r = once(method, url, body, action, auth?.header(method, path))
            if (r.status == 401 && auth != null) {
                if (!auth.challenged(r.www)) throw IOException("router_auth_unsupported")
                r = once(method, url, body, action, auth.header(method, path))
                if (r.status == 401) throw IOException("router_auth")
            }
            r
        } catch (_: SocketTimeoutException) { throw IOException("router_timeout")
        } catch (_: ConnectException) { throw IOException("router_unreachable")
        } catch (_: NoRouteToHostException) { throw IOException("router_unreachable") }
    }

    suspend fun get(url: String, auth: DigestSession? = null): String {
        val r = send("GET", url, null, null, auth)
        if (r.status != 200) throw IOException(if (r.status == 401) "router_auth" else "router_http_${r.status}")
        return r.body
    }

    /** One SOAP action; returns the answer's argument values, throws "router_fault_<code>" for a UPnP error. */
    suspend fun call(controlUrl: String, serviceType: String, action: String, args: List<Pair<String, String>> = emptyList(), auth: DigestSession? = null): Map<String, String> {
        val r = send("POST", controlUrl, Soap.envelope(serviceType, action, args), "$serviceType#$action", auth)
        if (r.status == 200) return Soap.values(r.body)
        Soap.fault(r.body)?.let { throw IOException(Soap.faultKey(it)) }
        throw IOException(if (r.status == 401) "router_auth" else "router_http_${r.status}")
    }
}
