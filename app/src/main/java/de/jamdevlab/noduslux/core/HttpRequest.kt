package de.jamdevlab.noduslux.core

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

data class KeyValueRow(val key: String = "", val value: String = "", val enabled: Boolean = true)

enum class HttpBodyType { NONE, RAW, JSON, FORM }
enum class HttpAuthType { NONE, BASIC, BEARER }

/** Everything the user can set for one request. Credentials live only as long as this object. */
data class HttpRequestSpec(
    val method: String = "GET",
    val url: String = "",
    val headers: List<KeyValueRow> = emptyList(),
    val bodyType: HttpBodyType = HttpBodyType.NONE,
    val body: String = "",
    val form: List<KeyValueRow> = emptyList(),
    val auth: HttpAuthType = HttpAuthType.NONE,
    val user: String = "",
    val password: String = "",
    val token: String = "",
    val followRedirects: Boolean = false,
    val timeoutSec: Int = 10,
)

/** Ready to send: final headers and body bytes (null = no body). */
class HttpRequest(val method: String, val url: String, val headers: List<Pair<String, String>>, val body: ByteArray?)

object HttpRequests {
    val METHODS = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")

    /** HttpURLConnection turns a GET with a body into a POST, so only these methods send one. */
    fun canHaveBody(method: String) = method in setOf("POST", "PUT", "PATCH", "DELETE")

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun dec(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (_: IllegalArgumentException) { s }

    /** key=value pairs joined with &; rows without a key are skipped. Used for the query and for form bodies. */
    fun encodePairs(rows: List<KeyValueRow>): String =
        rows.filter { it.enabled && it.key.isNotEmpty() }.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

    /** Query parameters of [url] as rows (decoded); empty when there is no query. */
    fun parseQuery(url: String): List<KeyValueRow> {
        val q = url.substringBefore('#').substringAfter('?', "")
        if (q.isEmpty()) return emptyList()
        return q.split('&').filter { it.isNotEmpty() }.map { KeyValueRow(dec(it.substringBefore('=')), dec(it.substringAfter('=', ""))) }
    }

    /** [url] with its query replaced by the enabled [rows]; a fragment stays. */
    fun withQuery(url: String, rows: List<KeyValueRow>): String {
        val fragment = url.substringAfter('#', "").let { if ('#' in url) "#$it" else "" }
        val base = url.substringBefore('#').substringBefore('?')
        val q = encodePairs(rows)
        return base + (if (q.isEmpty()) "" else "?$q") + fragment
    }

    /** Name match is case-insensitive, as in HTTP. */
    private fun List<Pair<String, String>>.has(name: String) = any { it.first.equals(name, ignoreCase = true) }

    /**
     * Headers sent: the enabled rows of the user first, then the ones the body type and the auth need,
     * unless the user already set that header (user wins).
     */
    fun mergeHeaders(spec: HttpRequestSpec): List<Pair<String, String>> {
        val out = spec.headers.filter { it.enabled && it.key.isNotBlank() }.map { it.key.trim() to it.value }.toMutableList()
        if (canHaveBody(spec.method)) contentType(spec.bodyType)?.let { if (!out.has("Content-Type")) out += "Content-Type" to it }
        authorization(spec)?.let { if (!out.has("Authorization")) out += "Authorization" to it }
        return out
    }

    fun contentType(type: HttpBodyType): String? = when (type) {
        HttpBodyType.NONE -> null
        HttpBodyType.RAW -> "text/plain; charset=utf-8"
        HttpBodyType.JSON -> "application/json"
        HttpBodyType.FORM -> "application/x-www-form-urlencoded"
    }

    fun authorization(spec: HttpRequestSpec): String? = when (spec.auth) {
        HttpAuthType.NONE -> null
        HttpAuthType.BASIC -> if (spec.user.isEmpty() && spec.password.isEmpty()) null
        else "Basic " + Base64.getEncoder().encodeToString("${spec.user}:${spec.password}".toByteArray())
        HttpAuthType.BEARER -> spec.token.trim().takeIf { it.isNotEmpty() }?.let { "Bearer $it" }
    }

    fun bodyBytes(spec: HttpRequestSpec): ByteArray? {
        if (!canHaveBody(spec.method)) return null
        return when (spec.bodyType) {
            HttpBodyType.NONE -> null
            HttpBodyType.RAW, HttpBodyType.JSON -> spec.body.toByteArray()
            HttpBodyType.FORM -> encodePairs(spec.form).toByteArray()
        }
    }

    /** Null when the URL is not an http(s) address. */
    fun build(spec: HttpRequestSpec): HttpRequest? {
        val target = HttpTarget.normalize(spec.url) ?: return null
        return HttpRequest(spec.method, target, mergeHeaders(spec), bodyBytes(spec))
    }
}

/** Re-indents JSON text without parsing values: order and number formats stay as sent. */
object JsonPretty {
    /** Null when [src] is not an object or array, or its brackets or quotes do not match. */
    fun pretty(src: String, indent: Int = 2): String? {
        val t = src.trim()
        if (t.isEmpty() || (t[0] != '{' && t[0] != '[')) return null
        val out = StringBuilder()
        var depth = 0; var inString = false; var escaped = false
        fun newline() { out.append('\n').append(" ".repeat(depth * indent)) }
        var i = 0
        while (i < t.length) {
            val ch = t[i]
            if (inString) {
                out.append(ch)
                if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') inString = false
            } else when (ch) {
                '"' -> { inString = true; out.append(ch) }
                '{', '[' -> {
                    out.append(ch)
                    // An empty container stays on one line.
                    var j = i + 1
                    while (j < t.length && t[j].isWhitespace()) j++
                    if (j < t.length && (t[j] == '}' || t[j] == ']')) { out.append(t[j]); i = j } else { depth++; newline() }
                }
                '}', ']' -> { depth--; if (depth < 0) return null; newline(); out.append(ch) }
                ',' -> { out.append(ch); newline() }
                ':' -> out.append(": ")
                else -> if (!ch.isWhitespace()) out.append(ch)
            }
            i++
        }
        return if (inString || depth != 0) null else out.toString()
    }
}
