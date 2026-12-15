package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpRequestTest {
    private fun kv(k: String, v: String, on: Boolean = true) = KeyValueRow(k, v, on)

    @Test fun queryRoundTrip() {
        val rows = listOf(kv("q", "a b&c"), kv("x", "ä"), kv("off", "1", on = false), kv("", "skipped"))
        val url = HttpRequests.withQuery("https://example.com/p?old=1#frag", rows)
        assertEquals("https://example.com/p?q=a+b%26c&x=%C3%A4#frag", url)
        assertEquals(listOf(kv("q", "a b&c"), kv("x", "ä")), HttpRequests.parseQuery(url))
    }

    @Test fun withoutRowsTheQueryIsRemoved() = assertEquals("https://e.org/a", HttpRequests.withQuery("https://e.org/a?x=1", emptyList()))

    @Test fun parseQueryIsLenient() {
        assertEquals(emptyList<KeyValueRow>(), HttpRequests.parseQuery("https://e.org/a"))
        assertEquals(listOf(kv("a", ""), kv("b", "100%")), HttpRequests.parseQuery("https://e.org/?a&b=100%&&"))
    }

    @Test fun userHeadersWinOverPresets() {
        val spec = HttpRequestSpec(
            method = "POST", url = "e.org", bodyType = HttpBodyType.JSON,
            headers = listOf(kv("content-type", "application/vnd.api+json"), kv("X-Off", "1", on = false), kv("X-A", "1")),
            auth = HttpAuthType.BEARER, token = " tok ",
        )
        assertEquals(
            listOf("content-type" to "application/vnd.api+json", "X-A" to "1", "Authorization" to "Bearer tok"),
            HttpRequests.mergeHeaders(spec),
        )
    }

    @Test fun basicAuthAndExplicitAuthorizationHeader() {
        val basic = HttpRequestSpec(auth = HttpAuthType.BASIC, user = "user", password = "pass")
        assertEquals("Basic dXNlcjpwYXNz", HttpRequests.authorization(basic))
        assertEquals(listOf("Authorization" to "mine"), HttpRequests.mergeHeaders(basic.copy(headers = listOf(kv("Authorization", "mine")))))
        assertNull(HttpRequests.authorization(HttpRequestSpec(auth = HttpAuthType.BEARER, token = " ")))
    }

    @Test fun bodyOnlyForMethodsThatAllowIt() {
        val form = HttpRequestSpec(method = "POST", bodyType = HttpBodyType.FORM, form = listOf(kv("a", "1 2"), kv("b", "", on = false)))
        assertArrayEquals("a=1+2".toByteArray(), HttpRequests.bodyBytes(form))
        assertEquals("application/x-www-form-urlencoded", HttpRequests.mergeHeaders(form).single().second)
        assertNull(HttpRequests.bodyBytes(form.copy(method = "GET")))
        assertEquals(emptyList<Pair<String, String>>(), HttpRequests.mergeHeaders(form.copy(method = "GET")))
        assertArrayEquals("{}".toByteArray(), HttpRequests.bodyBytes(HttpRequestSpec(method = "PUT", bodyType = HttpBodyType.JSON, body = "{}")))
    }

    @Test fun buildNormalizesUrl() {
        assertEquals("https://example.com/x", HttpRequests.build(HttpRequestSpec(url = "example.com/x"))!!.url)
        assertNull(HttpRequests.build(HttpRequestSpec(url = "ftp://example.com")))
    }

    @Test fun prettyJson() {
        assertEquals("{\n  \"a\": [\n    1,\n    {\n      \"b\": \"x, {y}\"\n    }\n  ],\n  \"c\": {},\n  \"d\": []\n}",
            JsonPretty.pretty("""{"a":[1, {"b":"x, {y}"}],"c": { },"d":[]}"""))
        assertEquals("[\n  \"q\\\"\"\n]", JsonPretty.pretty("""["q\""]"""))
    }

    @Test fun prettyRejectsNonJson() {
        assertNull(JsonPretty.pretty("<html></html>"))
        assertNull(JsonPretty.pretty("{\"a\":"))
        assertNull(JsonPretty.pretty("{\"a\":\"x}"))
        assertNull(JsonPretty.pretty("{}}"))
    }
}
