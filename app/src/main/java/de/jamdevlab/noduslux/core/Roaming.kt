package de.jamdevlab.noduslux.core

/** Which fast-roaming helpers an access point announces: 802.11k (neighbor reports), v (BSS transition), r (fast transition). */
data class RoamingSupport(val k: Boolean, val v: Boolean, val r: Boolean) {
    val any get() = k || v || r
}

/** Reads the information elements of a scan result; an element is its id and the payload without id and length. */
object RoamingIe {
    private const val RSN = 48
    private const val MOBILITY_DOMAIN = 54
    private const val RM_ENABLED = 70
    private const val EXT_CAPABILITIES = 127

    /** AKM suite types of 00-0F-AC that mean fast transition: 3 FT-802.1X, 4 FT-PSK, 9 FT-SAE, 13 FT-802.1X-SHA384. */
    private val FT_AKM = setOf(3, 4, 9, 13)

    private fun bit(b: ByteArray, n: Int) = n / 8 < b.size && (b[n / 8].toInt() shr (n % 8)) and 1 == 1

    fun parse(elements: List<Pair<Int, ByteArray>>): RoamingSupport {
        fun of(id: Int) = elements.firstOrNull { it.first == id }?.second
        // k: bit 1 of the first RM capability octet is "Neighbor Report". v: bit 19 of Extended Capabilities is "BSS Transition".
        val k = of(RM_ENABLED)?.let { bit(it, 1) } == true
        val v = of(EXT_CAPABILITIES)?.let { bit(it, 19) } == true
        val r = of(MOBILITY_DOMAIN) != null || of(RSN)?.let(::rsnHasFt) == true
        return RoamingSupport(k, v, r)
    }

    /** True if one of the AKM suites in an RSN element is a fast-transition one; malformed elements count as false. */
    fun rsnHasFt(rsn: ByteArray): Boolean {
        fun u16(o: Int) = (rsn[o].toInt() and 0xFF) or ((rsn[o + 1].toInt() and 0xFF) shl 8)
        var o = 2 + 4 // version, group cipher
        if (rsn.size < o + 2) return false
        o += 2 + u16(o) * 4 // pairwise ciphers
        if (rsn.size < o + 2) return false
        val n = u16(o); o += 2
        if (rsn.size < o + n * 4) return false
        return (0 until n).any { i ->
            val s = o + i * 4
            rsn[s].toInt() == 0x00 && rsn[s + 1].toInt() == 0x0F && rsn[s + 2].toInt() == 0xAC.toByte().toInt() && (rsn[s + 3].toInt() and 0xFF) in FT_AKM
        }
    }
}

/** Groups scan results: BSSIDs of one physical access point, and several access points under one SSID (mesh, repeaters). */
object ApGroups {
    /** BSSID with the locally-administered bit and the last nibble cleared: the virtual BSSIDs of one radio chip share it. */
    fun apKey(bssid: String): String? {
        val p = bssid.split(':')
        if (p.size != 6) return null
        val b = p.map { it.toIntOrNull(16) ?: return null }
        return (listOf(b[0] and 0x02.inv()) + b.subList(1, 5) + listOf(b[5] and 0xF0)).joinToString(":") { "%02x".format(it) }
    }

    /** Per SSID the number of physical access points, only for SSIDs seen on two or more. */
    fun meshNodes(nets: List<WifiNet>): Map<String, Int> =
        nets.filter { it.ssid != null }.groupBy { it.ssid!! }
            .mapValues { (_, l) -> l.map { apKey(it.bssid) ?: it.bssid }.distinct().size }
            .filterValues { it >= 2 }
}
