package de.jamdevlab.noduslux.core

import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.security.SecureRandom

/** A UPnP error from a SOAP fault body. */
data class SoapFault(val code: Int, val description: String?)

data class UpnpService(val type: String, val controlUrl: String)

/** SOAP and device description handling for TR-064 and UPnP-IGD. Flat regex parsing is enough for these documents. */
object Soap {
    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    fun envelope(serviceType: String, action: String, args: List<Pair<String, String>> = emptyList()): String =
        "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"$serviceType\">" +
            args.joinToString("") { (k, v) -> "<$k>${escape(v)}</$k>" } + "</u:$action></s:Body></s:Envelope>"

    /** All leaf elements of a response as name to text (the response wrapper has children, so it is skipped). */
    fun values(xml: String): Map<String, String> =
        Regex("<([A-Za-z][\\w.:-]*)>([^<]*)</\\1>").findAll(xml).associate { it.groupValues[1] to unescape(it.groupValues[2].trim()) }

    fun fault(xml: String): SoapFault? {
        val code = Regex("<errorCode>\\s*(\\d+)\\s*</errorCode>").find(xml)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return SoapFault(code, tag(xml, "errorDescription"))
    }

    fun tag(xml: String, name: String): String? =
        Regex("<$name>\\s*([^<]*?)\\s*</$name>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.let(::unescape)?.takeIf { it.isNotEmpty() }

    /** Inner text of every `<name>...</name>` block. */
    fun blocks(xml: String, name: String): List<String> =
        Regex("<$name>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(xml).map { it.groupValues[1] }.toList()

    fun services(description: String): List<UpnpService> = blocks(description, "service").mapNotNull { b ->
        UpnpService(tag(b, "serviceType") ?: return@mapNotNull null, tag(b, "controlURL") ?: return@mapNotNull null)
    }

    /** The service whose type ends with [suffix] such as "WANIPConnection:1" (or contains it, for "WANIPConnection"). */
    fun find(services: List<UpnpService>, suffix: String) = services.firstOrNull { it.type.endsWith(suffix) } ?: services.firstOrNull { ":$suffix:" in it.type }

    /** Throws [IOException] for a malformed address; the router's answer decides what comes in here. */
    fun resolve(base: String, relative: String): String =
        try { URI(base).resolve(URI(relative)).toString() } catch (e: URISyntaxException) { throw IOException("bad address: $relative", e) }

    /** Error code for the UI; "router_fault_606" etc. Unknown codes keep their number. */
    fun faultKey(f: SoapFault) = "router_fault_${f.code}"
}

/** HTTP Digest (RFC 2617, MD5, qop=auth) as used by the FRITZ!Box SOAP interface. */
object Digest {
    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private val rng = SecureRandom()

    fun params(challenge: String): Map<String, String> =
        Regex("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]+))").findAll(challenge).associate { it.groupValues[1].lowercase() to it.groupValues[2].ifEmpty { it.groupValues[3] } }

    /** Authorization header value for [challenge], or null when it is not a Digest MD5 challenge. */
    fun header(
        challenge: String, user: String, password: String, method: String, uri: String, nc: Int = 1,
        cnonce: String = ByteArray(8).also(rng::nextBytes).joinToString("") { "%02x".format(it) },
    ): String? {
        if (!challenge.trimStart().startsWith("Digest", ignoreCase = true)) return null
        val p = params(challenge)
        val realm = p["realm"] ?: return null
        val nonce = p["nonce"] ?: return null
        if (p["algorithm"]?.equals("MD5", ignoreCase = true) == false) return null
        val ha1 = md5("$user:$realm:$password")
        val ha2 = md5("$method:$uri")
        val qop = p["qop"]?.split(',')?.map { it.trim() }?.firstOrNull { it == "auth" }
        val ncText = "%08x".format(nc)
        val response = if (qop != null) md5("$ha1:$nonce:$ncText:$cnonce:$qop:$ha2") else md5("$ha1:$nonce:$ha2")
        return buildString {
            append("Digest username=\"${user.replace("\"", "")}\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\"")
            if (qop != null) append(", qop=$qop, nc=$ncText, cnonce=\"$cnonce\"")
            p["opaque"]?.let { append(", opaque=\"$it\"") }
        }
    }
}

/** Credentials plus the last challenge, so later requests reuse the nonce. Lives only in memory. */
class DigestSession(private val user: String, private val password: String) {
    private var challenge: String? = null
    private var nc = 0

    fun header(method: String, uri: String): String? = challenge?.let { Digest.header(it, user, password, method, uri, ++nc) }

    /** Takes a new challenge from a 401 answer; false if it is not one we can answer. */
    fun challenged(www: String?): Boolean { challenge = www; nc = 0; return www != null && Digest.header(www, user, password, "GET", "/") != null }
}
