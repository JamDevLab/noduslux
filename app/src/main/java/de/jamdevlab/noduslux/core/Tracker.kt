package de.jamdevlab.noduslux.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class TrackerKind { AIRTAG, FIND_MY_ACCESSORY, APPLE_DEVICE, SAMSUNG, TILE, GOOGLE, CHIPOLO, PEBBLEBEE, DULT }

/** Separated from its owner is the state that matters for unwanted tracking; near the owner it is expected. */
enum class TrackerState { SEPARATED, NEAR_OWNER, UNKNOWN }

/**
 * How a tracker can be made to play a sound without being its owner.
 * [serviceKey] is matched as a lowercase substring of the GATT service UUID (Apple and Pebblebee use 16-bit UUIDs).
 * Sources: DULT = IETF draft-ietf-dult-accessory-protocol-01 (3.11, 3.13.4); the others were read from
 * seemoo-lab/AirGuard (Apache-2.0) as protocol reference only.
 */
enum class SoundProtocol(val serviceKey: String, val characteristic: String, val start: ByteArray) {
    DULT("15190001-12f4-c226-88ed-2ac5579f2a85", "8e0c0001-1d68-fb92-bf61-48377421680e", byteArrayOf(0x00, 0x03)), // Sound_Start 0x0300, little endian
    AIRTAG("7dfc9000-7d1c-4951-86aa-8d9728f8d66c", "7dfc9001-7d1c-4951-86aa-8d9728f8d66c", byteArrayOf(0xAF.toByte())),
    FIND_MY("fd44", "4f860003-943b-49ef-bed4-2f730304427a", byteArrayOf(0x01, 0x00, 0x03)),
    PEBBLEBEE("fa25", "00002c02-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01)),
}

class TrackerInfo(val kind: TrackerKind, val state: TrackerState, val sound: SoundProtocol?) {
    /** Sound only makes sense (and is only allowed by DULT) while the tag is away from its owner. */
    val canPlaySound get() = sound != null && state != TrackerState.NEAR_OWNER
}

/** Recognizes location trackers from the raw advertisement; null for everything else. Pure, so fixtures can test it. */
object TrackerDetect {
    private const val APPLE = 0x004C
    private const val SEPARATED_LENGTH = 0x19 // Offline Finding payload; the near-owner form is 0x02

    private fun uuid16(d: ByteArray) = (d[0].toInt() and 0xFF) or ((d[1].toInt() and 0xFF) shl 8)

    fun classify(raw: ByteArray?): TrackerInfo? {
        if (raw == null) return null
        val ads = Ble.adStructures(raw)
        val mfg = ads.filter { it.first == 0xFF && it.second.size >= 2 }.associate { uuid16(it.second) to it.second.copyOfRange(2, it.second.size) }
        val service = ads.filter { it.first == 0x16 && it.second.size >= 2 }.associate { uuid16(it.second) to it.second.copyOfRange(2, it.second.size) }
        // 16-bit service UUID lists (types 0x02 and 0x03).
        val listed = ads.filter { (it.first == 0x02 || it.first == 0x03) && it.second.size >= 2 }.flatMap { a -> a.second.toList().chunked(2).filter { it.size == 2 }.map { uuid16(it.toByteArray()) } }.toSet()
        fun has(u: Int) = u in service || u in listed

        var info: TrackerInfo? = null
        val a = mfg[APPLE]
        if (a != null && a.size >= 3 && a[0] == 0x12.toByte()) {
            val state = when (a[1].toInt()) { SEPARATED_LENGTH -> TrackerState.SEPARATED; 0x02 -> TrackerState.NEAR_OWNER; else -> TrackerState.UNKNOWN }
            // Status byte bits 4-5: 1 = AirTag, 2 = other Find My accessory, 0 = an Apple device (AirPods, iPhone ...).
            info = when ((a[2].toInt() shr 4) and 0x03) {
                1 -> TrackerInfo(TrackerKind.AIRTAG, state, SoundProtocol.AIRTAG)
                2 -> TrackerInfo(TrackerKind.FIND_MY_ACCESSORY, state, SoundProtocol.FIND_MY)
                else -> TrackerInfo(TrackerKind.APPLE_DEVICE, state, null)
            }
        }
        service[0xFD5A]?.takeIf { it.isNotEmpty() && (it[0].toInt() and 0xF8) == 0x10 }?.let { d ->
            // Low three bits: 001, 010, 011 = offline (separated); anything else = connected to the owner's phone.
            val low = d[0].toInt() and 0x07
            info = TrackerInfo(TrackerKind.SAMSUNG, if (low in 1..3) TrackerState.SEPARATED else TrackerState.NEAR_OWNER, null)
        }
        if (info == null && 0xFD59 in service) info = TrackerInfo(TrackerKind.SAMSUNG, TrackerState.UNKNOWN, null)
        service[0xFEAA]?.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it == 0x40 || it == 0x41 }?.let {
            // Google Find My Device network (Eddystone-FMDN frame): 0x41 = unwanted tracking protection mode, i.e. separated.
            info = TrackerInfo(TrackerKind.GOOGLE, if (it == 0x41) TrackerState.SEPARATED else TrackerState.NEAR_OWNER, SoundProtocol.DULT)
        }
        if (info == null && (has(0xFEED) || has(0xFEEC))) info = TrackerInfo(TrackerKind.TILE, TrackerState.UNKNOWN, null)
        if (info == null && has(0xFE33)) info = TrackerInfo(TrackerKind.CHIPOLO, TrackerState.UNKNOWN, null)
        if (info == null && has(0xFA25)) info = TrackerInfo(TrackerKind.PEBBLEBEE, TrackerState.UNKNOWN, SoundProtocol.PEBBLEBEE)
        // DULT: service data 0xFCB2 = network ID, then the near-owner bit (least significant bit of the next byte).
        service[0xFCB2]?.takeIf { it.size >= 2 }?.let { d ->
            val state = if ((d[1].toInt() and 1) == 1) TrackerState.NEAR_OWNER else TrackerState.SEPARATED
            info = TrackerInfo(info?.kind ?: TrackerKind.DULT, state, SoundProtocol.DULT)
        }
        return info
    }
}

class GeoPoint(val lat: Double, val lon: Double) {
    /** Haversine distance in metres. */
    fun distanceTo(o: GeoPoint): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat); val p2 = Math.toRadians(o.lat)
        val dp = p2 - p1; val dl = Math.toRadians(o.lon - lon)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(sqrt(h))
    }
}

enum class SuspectReason { LONG_TIME, MOVED }

/** One tracker (one address) as seen during this session. */
class Sighting(val address: String, var info: TrackerInfo, val firstSeen: Long, val first: GeoPoint?) {
    var lastSeen = firstSeen
    var count = 0
    var rssi = 0
    /** Furthest distance from the first sighting at which it was still seen, if location was available. */
    var movedMeters = 0.0
    internal var lastSample = Long.MIN_VALUE / 2
}

/** Sightings of one session. Nothing is stored beyond it; addresses rotate (AirTags about every 15 min when near the owner). */
class TrackerSession(private val maxEntries: Int = 200, private val suspectAfterMs: Long = 10 * 60_000L, private val suspectMeters: Double = 300.0) {
    private val map = LinkedHashMap<String, Sighting>()
    val history = RssiHistory(windowMs = 180_000)

    fun all(): List<Sighting> = map.values.toList()

    fun see(address: String, info: TrackerInfo, time: Long, rssi: Int, where: GeoPoint?) {
        val s = map.getOrPut(address) { Sighting(address, info, time, where) }
        s.info = info; s.lastSeen = time; s.count++; s.rssi = rssi
        if (where != null && s.first != null) s.movedMeters = maxOf(s.movedMeters, s.first.distanceTo(where))
        if (time - s.lastSample >= 1_000) { s.lastSample = time; history.add(address, time, rssi) }
        if (map.size > maxEntries) map.values.minByOrNull { it.lastSeen }?.let { map.remove(it.address) }
    }

    /** "Follows me": seen over a long time, or at places far apart. A tag that is near its owner does not count. */
    fun suspect(s: Sighting): Set<SuspectReason> {
        if (s.info.state == TrackerState.NEAR_OWNER) return emptySet()
        return buildSet {
            if (s.lastSeen - s.firstSeen >= suspectAfterMs) add(SuspectReason.LONG_TIME)
            if (s.movedMeters >= suspectMeters) add(SuspectReason.MOVED)
        }
    }
}
