package de.jamdevlab.noduslux.core

/** IPv4 helpers on plain Ints, so the logic stays testable without java.net. */
object Ipv4 {

    fun parse(text: String): Int? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        var value = 0
        for (p in parts) {
            if (p.isEmpty() || p.length > 3 || !p.all(Char::isDigit)) return null
            val n = p.toInt()
            if (n > 255) return null
            value = (value shl 8) or n
        }
        return value
    }

    fun format(ip: Int): String = "${ip ushr 24 and 255}.${ip ushr 16 and 255}.${ip ushr 8 and 255}.${ip and 255}"

    fun maskOf(prefix: Int): Int = if (prefix == 0) 0 else -1 shl (32 - prefix)
}

/** An IPv4 network such as 192.168.178.0/24. */
data class Subnet(val address: Int, val prefix: Int) {
    init { require(prefix in 0..32) }

    val mask get() = Ipv4.maskOf(prefix)
    val network get() = address and mask
    val broadcast get() = network or mask.inv()

    /** Usable host addresses; /31 and /32 have no network/broadcast reserve (RFC 3021). */
    val firstHost get() = if (prefix >= 31) network else network + 1
    val lastHost get() = if (prefix >= 31) broadcast else broadcast - 1
    val hostCount: Long get() = if (prefix >= 31) (1L shl (32 - prefix)) else (1L shl (32 - prefix)) - 2

    fun contains(ip: Int) = (ip and mask) == network

    /** All host addresses, in order. Callers limit the size (a /16 has 65,534 hosts). */
    fun hosts(): Sequence<Int> = generateSequence(firstHost) { if (it == lastHost) null else it + 1 }

    override fun toString() = "${Ipv4.format(network)}/$prefix"

    companion object {
        /** Parses "a.b.c.d/nn" or "a.b.c.d mask" (e.g. "10.0.0.5 255.255.255.0"). */
        fun parse(text: String): Subnet? {
            val t = text.trim()
            val (ipText, rest) = when {
                '/' in t -> t.substringBefore('/') to t.substringAfter('/')
                ' ' in t -> t.substringBefore(' ') to t.substringAfter(' ').trim()
                else -> t to "32"
            }
            val ip = Ipv4.parse(ipText) ?: return null
            val prefix = rest.toIntOrNull()?.takeIf { it in 0..32 }
                ?: Ipv4.parse(rest)?.let(::prefixOfMask)
                ?: return null
            return Subnet(ip, prefix)
        }

        /** Prefix length of a contiguous netmask, or null if the mask has holes. */
        fun prefixOfMask(mask: Int): Int? {
            val prefix = Integer.bitCount(mask)
            return if (Ipv4.maskOf(prefix) == mask) prefix else null
        }
    }
}
