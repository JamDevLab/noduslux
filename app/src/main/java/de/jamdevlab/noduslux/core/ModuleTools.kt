package de.jamdevlab.noduslux.core

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/** The network the module joined (`join` and `net` replies). */
data class ModuleJoin(val ssid: String, val ip: String, val mask: String, val gateway: String, val dns: String, val bssid: String, val channel: Int, val rssi: Int)

/** One DHCP server that answered the module's DISCOVER. */
data class DhcpOffer(val server: String, val offer: String, val mask: String, val router: String, val dns: String, val leaseSeconds: Long)

/** One captured 802.11 frame; [timeUs] is the module's clock (wraps after about 71 minutes). */
class CapturedFrame(val timeUs: Long, val length: Int, val rssi: Int, val data: ByteArray, val channel: Int = 0, val rate: Int = 0)

/** A `roam` event: the BSSID changed (or the link dropped and came back) after [gapMs] without a connection. */
data class ModuleRoamEvent(val from: String, val to: String, val rssiBefore: Int, val rssiAfter: Int, val channel: Int, val gapMs: Int)

/** One heard advertisement; [timeMs] is the module's clock, [data] the advertising or scan response payload, [event] the HCI report type (0 ADV_IND ... 4 SCAN_RSP). */
class AdvReport(val timeMs: Long, val address: String, val randomAddress: Boolean, val event: Int, val rssi: Int, val data: ByteArray)

/** One round of the channel heatmap, [second] after its start. */
class HeatRow(val second: Int, val channels: List<SurveyChannel>)

/** One sample of the Wi-Fi quality log; [rttTenths] is the gateway round trip in 0.1 ms, -1 when it did not answer, [rssi] 0 when the access point was gone. */
data class WlogSample(val n: Int, val rssi: Int, val channel: Int, val rttTenths: Int) {
    val lost get() = rttTenths < 0
}

/** Round trips in ms (null without any answer), RSSI in dBm, loss in percent over [count] samples. */
data class WlogStats(val count: Int, val rttMin: Double?, val rttAvg: Double?, val rttMax: Double?, val rssiAvg: Int?, val lossPercent: Double)

object ModuleTools {
    fun wlogSample(o: JSONObject) = WlogSample(o.optInt("n"), o.optInt("rssi"), o.optInt("ch"), o.optInt("rtt", -1))

    fun wlogStats(samples: List<WlogSample>): WlogStats {
        val rtt = samples.filterNot { it.lost }.map { it.rttTenths / 10.0 }
        val rssi = samples.map { it.rssi }.filter { it != 0 }
        return WlogStats(
            samples.size, rtt.minOrNull(), rtt.takeIf { it.isNotEmpty() }?.average(), rtt.maxOrNull(),
            rssi.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() },
            if (samples.isEmpty()) 0.0 else 100.0 * (samples.size - rtt.size) / samples.size,
        )
    }

    /** CSV for a spreadsheet: one row per sample, [everySeconds] apart; an empty rtt means lost. */
    fun wlogCsv(samples: List<WlogSample>, everySeconds: Int): String = buildString {
        append("second,rssi_dbm,channel,rtt_ms\n")
        samples.forEach { s ->
            append(s.n * everySeconds).append(',').append(if (s.rssi == 0) "" else s.rssi.toString()).append(',').append(s.channel).append(',')
            if (!s.lost) append(s.rttTenths / 10).append('.').append(s.rttTenths % 10)
            append('\n')
        }
    }

    fun join(o: JSONObject) = ModuleJoin(
        o.optString("ssid"), o.optString("ip"), o.optString("mask"), o.optString("gw"), o.optString("dns"),
        o.optString("bssid"), o.optInt("ch"), o.optInt("rssi"),
    )

    fun dhcp(o: JSONObject) = DhcpOffer(
        o.optString("server"), o.optString("offer"), o.optString("mask"), o.optString("router"), o.optString("dns"), o.optLong("lease"),
    )

    /** More than one server answering is the classic sign of a rogue DHCP server (or a second router). */
    fun dhcpQuality(offers: List<DhcpOffer>): Quality = when (offers.map { it.server }.distinct().size) {
        0 -> Quality.FAIR
        1 -> Quality.GOOD
        else -> Quality.POOR
    }

    fun frame(o: JSONObject): CapturedFrame? = runCatching {
        CapturedFrame(o.optLong("t"), o.optInt("len"), o.optInt("rssi"), Base64.getDecoder().decode(o.optString("d")), o.optInt("ch"), o.optInt("rate"))
    }.getOrNull()

    fun roam(o: JSONObject) = ModuleRoamEvent(o.optString("from"), o.optString("to"), o.optInt("rssi_before"), o.optInt("rssi_after"), o.optInt("ch"), o.optInt("ms"))

    fun adv(o: JSONObject): AdvReport? = runCatching {
        val hex = o.optString("d")
        AdvReport(o.optLong("t"), o.optString("a"), o.optInt("at") != 0, o.optInt("et"), o.optInt("rssi"), ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
    }.getOrNull()

    /** Where a firmware file belongs, judged by its first bytes: app image 0x10000, bootloader 0x1000, merged full image 0x0; null when it looks like none of them. */
    fun guessFlashOffset(b: ByteArray): Int? {
        fun le32(i: Int) = if (i + 4 <= b.size) (b[i].toLong() and 0xff) or ((b[i + 1].toLong() and 0xff) shl 8) or ((b[i + 2].toLong() and 0xff) shl 16) or ((b[i + 3].toLong() and 0xff) shl 24) else -1L
        return when {
            b.size > 0x10000 && b[0] == 0xFF.toByte() && b[0x1000] == 0xE9.toByte() -> 0
            b.size > 36 && b[0] == 0xE9.toByte() && le32(32) == 0xABCD5432L -> APP_OFFSET // app descriptor magic
            b.isNotEmpty() && b[0] == 0xE9.toByte() -> 0x1000
            else -> null
        }
    }

    /** The advertisements as one device each (latest RSSI wins), for the Bluetooth list. */
    fun advDevices(reports: List<AdvReport>): List<BleDevice> = reports.groupBy { it.address }.map { (address, list) ->
        val last = list.last()
        val ad = list.flatMap { Ble.adStructures(it.data) }
        fun first(vararg types: Int) = ad.firstOrNull { it.first in types }?.second
        val company = first(0xFF)?.takeIf { it.size >= 2 }?.let { (it[0].toInt() and 0xff) or ((it[1].toInt() and 0xff) shl 8) }
        val services = ad.filter { it.first == 0x02 || it.first == 0x03 }.flatMap { (_, d) ->
            d.toList().chunked(2).filter { it.size == 2 }.map { "0000%02x%02x-0000-1000-8000-00805f9b34fb".format(it[1], it[0]) }
        }
        BleDevice(
            address, first(0x09, 0x08)?.toString(Charsets.UTF_8), last.rssi, company?.let { BleNames.company(it) }, first(0x0A)?.firstOrNull()?.toInt(),
            list.any { it.event == 0 || it.event == 1 }, last.timeMs, Ble.beaconKind(company, first(0xFF)?.takeIf { it.size >= 2 }?.let { it.copyOfRange(2, it.size) }, services),
            null, company, services, Ble.appearanceOf(last.data), last.data,
        )
    }.sortedByDescending { it.rssi }

    /** pcap with link type 256 (Bluetooth LE link layer with pseudo header): the advertising PDUs rebuilt from the module's reports, CRC zeroed. */
    fun blePcap(reports: List<AdvReport>, startMs: Long): ByteArray {
        val out = ByteArrayOutputStream()
        fun le32(v: Long) = repeat(4) { out.write(((v shr (8 * it)) and 0xff).toInt()) }
        fun le16(v: Int) = repeat(2) { out.write((v shr (8 * it)) and 0xff) }
        le32(0xa1b2c3d4); le16(2); le16(4); le32(0); le32(0); le32(65535); le32(256)
        val first = reports.firstOrNull()?.timeMs ?: 0
        for (r in reports) {
            val pdu = when (r.event) { 0 -> 0; 1 -> 1; 2 -> 6; 3 -> 2; else -> 4 } // HCI report type to advertising PDU type
            val addr = r.address.split(':').map { it.toIntOrNull(16) ?: 0 }.reversed() // on air the address is little endian
            val body = ByteArrayOutputStream().apply {
                write(0); write(r.rssi); write(0); write(0) // channel unknown, signal, noise, access address offenses
                le(this, 0x8e89bed6L, 4); le(this, 0x13, 2) // flags: de-whitened, signal valid, reference access address valid
                le(this, 0x8e89bed6L, 4) // advertising access address
                write(pdu or (if (r.randomAddress) 0x40 else 0)); write(6 + r.data.size)
                addr.forEach { write(it) }
                write(r.data)
                write(0); write(0); write(0) // CRC
            }.toByteArray()
            val us = startMs * 1000 + (r.timeMs - first) * 1000
            le32(us / 1_000_000); le32(us % 1_000_000); le32(body.size.toLong()); le32(body.size.toLong())
            out.write(body)
        }
        return out.toByteArray()
    }

    private fun le(o: ByteArrayOutputStream, v: Long, n: Int) = repeat(n) { o.write(((v shr (8 * it)) and 0xff).toInt()) }

    /** Radiotap header for one frame: flags, rate (500 kbit/s units), channel and signal. 15 bytes. */
    private fun radiotap(f: CapturedFrame): ByteArray {
        val freq = if (f.channel in 1..14) 2407 + 5 * f.channel else 0
        val flags = if (f.rate <= 22) 0x00A0 else 0x00C0 // 2 GHz + CCK / OFDM
        return byteArrayOf(0, 0, 15, 0, 0x2E, 0, 0, 0, 0, f.rate.toByte(), freq.toByte(), (freq shr 8).toByte(), flags.toByte(), (flags shr 8).toByte(), f.rssi.toByte())
    }

    fun isMac(text: String) = Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}").matches(text.trim())

    /**
     * A pcap file (link type 105, IEEE 802.11 without radiotap) that Wireshark opens.
     * [startMs]: wall clock of the first frame; later frames keep the module's spacing.
     */
    fun pcap(frames: List<CapturedFrame>, startMs: Long): ByteArray {
        val out = ByteArrayOutputStream()
        fun le32(v: Long) = repeat(4) { out.write(((v shr (8 * it)) and 0xff).toInt()) }
        fun le16(v: Int) = repeat(2) { out.write((v shr (8 * it)) and 0xff) }
        // Firmware 0.3.0 reports rate and channel: radiotap (127) keeps them; older firmware gets plain 802.11 (105).
        val tap = frames.any { it.rate > 0 }
        le32(0xa1b2c3d4); le16(2); le16(4); le32(0); le32(0); le32(65535); le32(if (tap) 127 else 105)
        val first = frames.firstOrNull()?.timeUs ?: 0
        for (f in frames) {
            val us = startMs * 1000 + ((f.timeUs - first) and 0xffffffffL) // unsigned: survives the 32-bit wrap
            val head = if (tap) radiotap(f) else ByteArray(0)
            le32(us / 1_000_000); le32(us % 1_000_000)
            le32((head.size + f.data.size).toLong()); le32((head.size + maxOf(f.length, f.data.size)).toLong())
            out.write(head)
            out.write(f.data)
        }
        return out.toByteArray()
    }

    /** The firmware image as base64 pieces of `ota_data` (the module says the [size] in its `ota_begin` reply). */
    fun otaChunks(image: ByteArray, size: Int): List<String> =
        (image.indices step size).map { Base64.getEncoder().encodeToString(image.copyOfRange(it, minOf(it + size, image.size))) }

    /** App slot offset in assets/firmware/flash.json: the only image an OTA update writes. */
    const val APP_OFFSET = 0x10000
}
