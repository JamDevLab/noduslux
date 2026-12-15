package de.jamdevlab.noduslux.core

object WakeOnLan {

    /** Accepts AA:BB:CC:DD:EE:FF, AA-BB-..., AABB.CCDD.EEFF and AABBCCDDEEFF. */
    fun parseMac(text: String): ByteArray? {
        val hex = text.trim().filter { it !in ":-. " }
        if (hex.length != 12 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun formatMac(mac: ByteArray): String = mac.joinToString(":") { "%02X".format(it) }

    /** Magic packet: 6 x 0xFF followed by the MAC address 16 times (102 bytes). */
    fun magicPacket(mac: ByteArray): ByteArray {
        require(mac.size == 6)
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }
    }
}
