package de.jamdevlab.noduslux.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** What the module reports in its `hello` reply. These fields never change meaning (protocol/README.md). [pin]: for the next Bluetooth pairing, only sent over USB. */
data class ModuleInfo(val name: String, val board: String, val firmware: String, val proto: Int, val mac: String, val caps: List<String>, val pin: String? = null)

/** One network from the module's own Wi-Fi scan. */
data class ModuleNet(val ssid: String, val bssid: String, val channel: Int, val rssi: Int, val auth: String)

/** One channel of a survey: estimated air time in percent and deauth/disassoc frames. */
data class SurveyChannel(val channel: Int, val frames: Int, val busyPercent: Int, val deauth: Int)

data class ApClient(val mac: String, val ip: String?, val rssi: Int)

sealed interface ModuleMessage {
    data class Reply(val id: Int, val ok: Boolean, val error: String?, val body: JSONObject) : ModuleMessage
    data class Event(val name: String, val body: JSONObject) : ModuleMessage
}

enum class ModuleState { OK, UPDATE_AVAILABLE, APP_TOO_OLD }

/** App side of protocol/README.md: one JSON object per line, the same over USB serial and BLE. */
object ModuleProtocol {
    const val VERSION = 1
    /** Since this firmware a Bluetooth connection needs a pairing PIN. */
    const val PIN_FIRMWARE = "0.4.0"

    fun request(id: Int, cmd: String, args: Map<String, Any?> = emptyMap()): String {
        val o = JSONObject().put("id", id).put("cmd", cmd)
        args.forEach { (k, v) -> if (v != null) o.put(k, if (v is List<*>) JSONArray(v) else v) }
        return o.toString() + "\n"
    }

    /** Null for the boot log and anything else that is not a protocol message. */
    fun parse(line: String): ModuleMessage? {
        val t = line.trim()
        if (!t.startsWith("{")) return null
        val o = runCatching { JSONObject(t) }.getOrNull() ?: return null
        return when {
            o.has("ev") -> ModuleMessage.Event(o.optString("ev"), o)
            o.has("id") -> ModuleMessage.Reply(o.optInt("id"), o.optBoolean("ok"), o.optString("error").ifEmpty { null }, o)
            else -> null
        }
    }

    fun info(o: JSONObject) = ModuleInfo(
        name = o.optString("name"),
        board = o.optString("board"),
        firmware = o.optString("fw"),
        proto = o.optInt("proto"),
        mac = o.optString("mac"),
        caps = o.optJSONArray("caps")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(),
        pin = o.optString("pin").ifEmpty { null },
    )

    fun net(o: JSONObject) = ModuleNet(o.optString("ssid"), o.optString("bssid"), o.optInt("ch"), o.optInt("rssi"), o.optString("auth"))

    fun survey(o: JSONObject) = SurveyChannel(o.optInt("ch"), o.optInt("frames"), o.optInt("busy").coerceIn(0, 100), o.optInt("deauth"))

    fun clients(o: JSONObject): List<ApClient> = o.optJSONArray("clients")?.let { a ->
        List(a.length()) { i -> a.getJSONObject(i).let { c -> ApClient(c.optString("mac"), c.optString("ip").ifEmpty { null }, c.optInt("rssi")) } }
    }.orEmpty()

    /** [bundled]: the firmware version inside the app (assets/firmware/flash.json), null when there is none. */
    fun state(info: ModuleInfo, bundled: String?): ModuleState = when {
        info.proto > VERSION -> ModuleState.APP_TOO_OLD
        bundled != null && compareVersions(info.firmware, bundled) < 0 -> ModuleState.UPDATE_AVAILABLE
        else -> ModuleState.OK
    }

    /** "0.10.0" > "0.9.1"; missing or non-numeric parts count as 0. */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Split for BLE writes of at most [size] bytes (MTU - 3). */
    fun chunks(line: String, size: Int): List<ByteArray> = line.encodeToByteArray().toList().chunked(size.coerceAtLeast(1)).map { it.toByteArray() }

    /** CH340/CH341 baud rate registers 0x1312 and 0x0F2C (as in the Linux ch341 driver). */
    fun ch34xBaud(baud: Int): Pair<Int, Int> {
        var factor = 1_532_620_800L / baud
        var divisor = 3
        while (factor > 0xfff0 && divisor > 0) { factor = factor shr 3; divisor-- }
        factor = 0x10000 - factor
        val d = divisor or 0x80 // without bit 7 the chip waits for a full buffer
        return ((factor and 0xff00).toInt() or d) to (factor and 0xff).toInt()
    }
}

/** Joins BLE notifications or USB reads into lines; a line longer than [max] bytes is dropped. */
class LineAssembler(private val max: Int = 1024) {
    private val buf = ByteArrayOutputStream()
    private var overflow = false

    fun feed(bytes: ByteArray, count: Int = bytes.size): List<String> {
        val lines = mutableListOf<String>()
        for (i in 0 until count) {
            val b = bytes[i]
            if (b == '\n'.code.toByte()) {
                if (!overflow) lines += buf.toByteArray().decodeToString().trimEnd('\r')
                buf.reset(); overflow = false
            } else if (buf.size() < max) buf.write(b.toInt()) else overflow = true
        }
        return lines
    }
}
