package de.jamdevlab.noduslux.core

sealed interface OuiResult {
    data class Vendor(val name: String) : OuiResult
    /** Locally administered bit set: randomized or private address, no vendor behind it. */
    data object Random : OuiResult
    data object Unknown : OuiResult
}

/**
 * Vendor lookup by the first three MAC bytes. [prefixes] is sorted; [vendors] runs in parallel.
 * The bundled list (assets/oui.txt, made by tools/make-oui.py) is the IEEE MA-L registry of
 * 2026-12-14 (https://standards-oui.ieee.org/oui/oui.txt); rerun the script to update it.
 */
class Oui(private val prefixes: IntArray, private val vendors: Array<String>) {

    fun lookup(mac: String): OuiResult {
        val hex = mac.filter { it.isLetterOrDigit() }
        if (hex.length < 6 || !hex.take(6).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return OuiResult.Unknown
        val prefix = hex.take(6).toInt(16)
        if (prefix and 0x020000 != 0) return OuiResult.Random
        val i = prefixes.binarySearch(prefix)
        return if (i >= 0) OuiResult.Vendor(vendors[i]) else OuiResult.Unknown
    }

    /** The vendor name only; null for random and unknown addresses. */
    fun vendor(mac: String): String? = (lookup(mac) as? OuiResult.Vendor)?.name

    companion object {
        /** Parses "AABBCC<TAB>Vendor" lines; the lines must be sorted by prefix, bad lines are skipped. */
        fun parse(lines: Sequence<String>): Oui {
            val p = ArrayList<Int>()
            val v = ArrayList<String>()
            for (line in lines) {
                val tab = line.indexOf('\t')
                if (tab != 6) continue
                val prefix = line.substring(0, 6).toIntOrNull(16) ?: continue
                if (p.isNotEmpty() && prefix <= p.last()) continue
                p += prefix; v += line.substring(7)
            }
            return Oui(p.toIntArray(), v.toTypedArray())
        }
    }
}
