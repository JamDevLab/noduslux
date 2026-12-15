package de.jamdevlab.noduslux.core

import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

object Ble {
    /**
     * Rough distance from signal strength (log-distance path loss). [txPowerAt1m] is the RSSI at
     * one metre (-59 dBm is typical when the device does not advertise it). Walls change it a lot.
     */
    fun distanceMeters(rssi: Int, txPowerAt1m: Int = -59, pathLossExponent: Double = 2.0): Double =
        10.0.pow((txPowerAt1m - rssi) / (10 * pathLossExponent))

    /**
     * Beacon formats from the advertisement: iBeacon is Apple manufacturer data starting 0x02 0x15,
     * Eddystone uses the 16-bit service UUID 0xFEAA.
     */
    fun beaconKind(companyId: Int?, manufacturerData: ByteArray?, serviceUuids: List<String>): BeaconKind? = when {
        companyId == 0x004C && manufacturerData != null && manufacturerData.size >= 2 &&
            manufacturerData[0] == 0x02.toByte() && manufacturerData[1] == 0x15.toByte() -> BeaconKind.IBEACON
        serviceUuids.any { it.lowercase().startsWith("0000feaa-") } -> BeaconKind.EDDYSTONE
        else -> null
    }

    /** AD structures (type, data) of a raw advertisement; stops at the first malformed length. */
    fun adStructures(raw: ByteArray): List<Pair<Int, ByteArray>> {
        val out = mutableListOf<Pair<Int, ByteArray>>()
        var i = 0
        while (i < raw.size) {
            val len = raw[i].toInt() and 0xFF
            if (len == 0 || i + 1 + len > raw.size) break
            out += (raw[i + 1].toInt() and 0xFF) to raw.copyOfRange(i + 2, i + 1 + len)
            i += 1 + len
        }
        return out
    }

    /** GAP appearance (AD type 0x19, little endian). */
    fun appearanceOf(raw: ByteArray): Int? =
        adStructures(raw).firstOrNull { it.first == 0x19 && it.second.size >= 2 }?.second
            ?.let { (it[0].toInt() and 0xFF) or ((it[1].toInt() and 0xFF) shl 8) }

    /** Running average of the time between advertisements; gaps over 5 s mean missed packets and are ignored. */
    fun interval(previous: Int?, deltaMs: Long): Int? = when {
        deltaMs <= 0 || deltaMs > 5_000 -> previous
        previous == null -> deltaMs.toInt()
        else -> (previous + 0.2 * (deltaMs - previous)).roundToInt()
    }

    /**
     * What the top two bits of the address suggest: 01 = resolvable private, 11 = static random, 00 = non-resolvable.
     * Android hides the real address type and public addresses can look the same, so this is only a hint.
     */
    fun addressHint(address: String): AddressHint {
        val first = address.take(2).toIntOrNull(16) ?: return AddressHint.UNKNOWN
        return when (first shr 6) {
            1 -> AddressHint.PRIVATE
            3 -> AddressHint.STATIC
            else -> AddressHint.UNKNOWN
        }
    }

    /** Key of the point nearest to ([x], [y]) within [maxDist] (same unit), or null when none is that close. */
    fun nearest(points: Map<String, Pair<Float, Float>>, x: Float, y: Float, maxDist: Float): String? =
        points.minByOrNull { (_, p) -> hypot(p.first - x, p.second - y) }
            ?.takeIf { (_, p) -> hypot(p.first - x, p.second - y) <= maxDist }?.key

    /** Warmer (1), colder (-1) or the same (0). RSSI jumps by a few dB on its own, so small changes count as the same. */
    fun trend(previous: Int?, current: Int, threshold: Int = 3): Int = when {
        previous == null -> 0
        current - previous >= threshold -> 1
        previous - current >= threshold -> -1
        else -> 0
    }

    /** Moving average: a single strong or weak packet moves the value only by [weight] of the difference. */
    fun smooth(previous: Int?, current: Int, weight: Double = 0.3): Int =
        if (previous == null) current else (previous + weight * (current - previous)).roundToInt()

    /**
     * Keeps the previous order and lets a device pass the one ahead only when it is stronger by more
     * than [hysteresis] dB, so the list does not jump under the finger. New devices are sorted in by strength.
     */
    fun stableOrder(previous: List<String>, rssi: Map<String, Int>, hysteresis: Int = 6): List<String> {
        val order = mutableListOf<String>()
        fun insert(id: String, margin: Int) {
            var i = order.size
            while (i > 0 && rssi.getValue(id) > rssi.getValue(order[i - 1]) + margin) i--
            order.add(i, id)
        }
        previous.distinct().filter { it in rssi }.forEach { insert(it, hysteresis) }
        rssi.keys.filter { it !in order }.sortedByDescending { rssi.getValue(it) }.forEach { insert(it, 0) }
        return order
    }
}

enum class BeaconKind { IBEACON, EDDYSTONE }

enum class AddressHint { PRIVATE, STATIC, UNKNOWN }

enum class Tunnel { FULL, SPLIT, NONE }

data class VpnRouting(val ipv4: Tunnel, val ipv6: Tunnel)

object VpnAnalysis {
    /**
     * Classifies the routes of the VPN interface (destination prefixes like "0.0.0.0/0"; excluded routes left out).
     * Full means all public addresses go through the tunnel, however the VPN splits its routes: "0.0.0.0/0",
     * OpenVPN's two /1 routes, or Tailscale's exit node, which routes everything except the local networks.
     */
    fun routing(destinations: List<String>): VpnRouting {
        val d = destinations.map { it.trim().lowercase() }.toSet()
        val v4 = d.filter { '.' in it }
        val v6 = d.filter { ':' in it }
        fun kind(all: List<String>, samples: List<String>) = when {
            all.isEmpty() -> Tunnel.NONE
            samples.all { routeFor(it, all) != null } -> Tunnel.FULL
            else -> Tunnel.SPLIT
        }
        return VpnRouting(ipv4 = kind(v4, PUBLIC_V4), ipv6 = kind(v6, PUBLIC_V6))
    }

    /** One public address in every /8 that is not private, loopback or multicast. */
    private val PUBLIC_V4 = (1..223).filter { it != 10 && it != 127 }.map { "$it.1.2.3" }

    /** Spread over the global unicast range 2000::/3. */
    private val PUBLIC_V6 = listOf("2001:4860:4860::8888", "2003::1", "2400::1", "2600::1", "2a00:1450::1", "2c0f::1", "3fff::1")

    /** The VPN route an address uses (longest prefix wins), or null when it goes around the tunnel. */
    fun routeFor(ip: String, routes: List<String>): String? {
        if (':' in ip) {
            val addr = v6Bytes(ip) ?: return null
            return routes.mapNotNull { r -> v6Prefix(r)?.let { Triple(r, it.first, it.second) } }
                .filter { (_, net, len) -> v6Match(addr, net, len) }
                .maxByOrNull { it.third }?.first
        }
        val addr = Ipv4.parse(ip) ?: return null
        return routes.mapNotNull { r -> Subnet.parse(r)?.let { r to it } }
            .filter { it.second.contains(addr) }
            .maxByOrNull { it.second.prefix }?.first
    }

    /** IPv6 literal to 16 bytes; never resolves a name. */
    private fun v6Bytes(text: String): ByteArray? {
        val t = text.trim().substringBefore('%')
        if (':' !in t || !t.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' || it == ':' || it == '.' }) return null
        return runCatching { java.net.InetAddress.getByName(t).address }.getOrNull()?.takeIf { it.size == 16 }
    }

    private fun v6Prefix(route: String): Pair<ByteArray, Int>? {
        val len = route.substringAfter('/', "").toIntOrNull()?.takeIf { it in 0..128 } ?: return null
        return v6Bytes(route.substringBefore('/'))?.let { it to len }
    }

    private fun v6Match(addr: ByteArray, net: ByteArray, len: Int): Boolean {
        for (bit in 0 until len) {
            val mask = 0x80 ushr (bit % 8)
            if ((addr[bit / 8].toInt() and mask) != (net[bit / 8].toInt() and mask)) return false
        }
        return true
    }

    /** IPv6 bypasses the tunnel when the real link has a global IPv6 address but the VPN does not route ::/0. */
    fun ipv6Leak(routing: VpnRouting, underlyingHasGlobalIpv6: Boolean) =
        underlyingHasGlobalIpv6 && routing.ipv6 != Tunnel.FULL
}
