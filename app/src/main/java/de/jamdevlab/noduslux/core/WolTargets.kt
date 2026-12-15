package de.jamdevlab.noduslux.core

import org.json.JSONArray
import org.json.JSONObject

/** A saved Wake-on-LAN target. [broadcast] and [port] fall back to the screen defaults when null. */
data class WolTarget(val name: String, val mac: String, val broadcast: String? = null, val port: Int? = null)

/** Saved targets as JSON (file `wol.json`, new format, a plain array). */
object WolTargets {
    const val MAX = 50

    fun encode(list: List<WolTarget>): String = JSONArray().apply {
        list.forEach { t ->
            put(JSONObject().put("name", t.name).put("mac", t.mac)
                .apply { t.broadcast?.let { put("broadcast", it) }; t.port?.let { put("port", it) } })
        }
    }.toString()

    /** Unreadable text or entries without a valid MAC are skipped, never thrown. */
    fun decode(text: String?): List<WolTarget> {
        val arr = runCatching { JSONArray(text ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val mac = key(o.optString("mac")) ?: return@mapNotNull null
            WolTarget(
                name = o.optString("name").ifBlank { mac },
                mac = mac,
                broadcast = o.optString("broadcast").takeIf { o.has("broadcast") && Ipv4.parse(it) != null },
                port = o.optInt("port", 0).takeIf { it in 1..65535 },
            )
        }.take(MAX)
    }

    /** Normalized MAC (AA:BB:CC:DD:EE:FF) or null. */
    fun key(mac: String): String? = WakeOnLan.parseMac(mac)?.let(WakeOnLan::formatMac)

    /** Adds [t], or replaces the entry with the same MAC (or with [replacing], when a MAC was edited). Keeps the order. */
    fun upsert(list: List<WolTarget>, t: WolTarget, replacing: String? = null): List<WolTarget> {
        val old = replacing?.let(::key)
        val index = list.indexOfFirst { it.mac == t.mac || it.mac == old }
        val without = list.filterIndexed { i, x -> i == index || (x.mac != t.mac && x.mac != old) }
        return if (index < 0) (without + t).takeLast(MAX) else without.map { if (it.mac == list[index].mac) t else it }
    }

    fun remove(list: List<WolTarget>, mac: String): List<WolTarget> = list.filterNot { it.mac == mac }
}
