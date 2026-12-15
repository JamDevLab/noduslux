package de.jamdevlab.noduslux.core

import java.io.ByteArrayOutputStream
import java.io.IOException

sealed interface SnmpValue {
    data class Int32(val v: Long) : SnmpValue
    data class Str(val bytes: ByteArray) : SnmpValue
    data object Null : SnmpValue
    data class Oid(val oid: String) : SnmpValue
    data class Ip(val address: String) : SnmpValue
    data class Counter32(val v: Long) : SnmpValue
    data class Gauge32(val v: Long) : SnmpValue
    data class TimeTicks(val v: Long) : SnmpValue
    data class Counter64(val v: ULong) : SnmpValue
    data object NoSuchObject : SnmpValue
    data object NoSuchInstance : SnmpValue
    data object EndOfMibView : SnmpValue
    data class Other(val tag: Int, val bytes: ByteArray) : SnmpValue
}

data class VarBind(val oid: String, val value: SnmpValue)

data class SnmpMessage(
    val version: Int, val community: String, val pduType: Int, val requestId: Int,
    val errorStatus: Int, val errorIndex: Int, val varbinds: List<VarBind>,
)

/** SNMP v1/v2c messages in BER (no network code). OIDs are dotted strings without a leading dot. */
object Snmp {
    const val V1 = 0
    const val V2C = 1
    const val GET = 0xA0
    const val GET_NEXT = 0xA1
    const val RESPONSE = 0xA2

    private const val INTEGER = 0x02
    private const val OCTETS = 0x04
    private const val NULL = 0x05
    private const val OID = 0x06
    private const val SEQUENCE = 0x30

    // ---- encoding

    private fun tlv(tag: Int, body: ByteArray): ByteArray {
        val len = body.size
        val lenBytes = when {
            len < 0x80 -> byteArrayOf(len.toByte())
            len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
            else -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
        }
        return byteArrayOf(tag.toByte()) + lenBytes + body
    }

    /** Minimal two's complement. */
    private fun int(v: Long): ByteArray {
        var n = 1
        while (n < 8 && v !in -(1L shl (8 * n - 1)) until (1L shl (8 * n - 1))) n++
        return tlv(INTEGER, ByteArray(n) { (v shr (8 * (n - 1 - it))).toByte() })
    }

    fun encodeOid(oid: String): ByteArray {
        val arcs = oid.split('.').map { it.toLongOrNull() ?: throw IllegalArgumentException("bad OID") }
        require(arcs.size >= 2 && arcs[0] in 0..2 && arcs.all { it >= 0 })
        val out = ByteArrayOutputStream()
        for (arc in listOf(arcs[0] * 40 + arcs[1]) + arcs.drop(2)) {
            val groups = mutableListOf((arc and 0x7F).toInt())
            var x = arc shr 7
            while (x > 0) { groups += ((x and 0x7F) or 0x80).toInt(); x = x shr 7 }
            groups.reversed().forEach { out.write(it) }
        }
        return tlv(OID, out.toByteArray())
    }

    /** A request with NULL values; [pduType] is [GET] or [GET_NEXT]. */
    fun request(version: Int, community: String, pduType: Int, requestId: Int, oids: List<String>): ByteArray {
        val binds = oids.map { tlv(SEQUENCE, encodeOid(it) + tlv(NULL, byteArrayOf())) }.fold(byteArrayOf()) { a, b -> a + b }
        val pdu = tlv(pduType, int(requestId.toLong()) + int(0) + int(0) + tlv(SEQUENCE, binds))
        return tlv(SEQUENCE, int(version.toLong()) + tlv(OCTETS, community.toByteArray(Charsets.ISO_8859_1)) + pdu)
    }

    // ---- decoding

    private class Reader(val b: ByteArray, var pos: Int = 0, val end: Int = b.size) {
        fun byte(): Int { if (pos >= end) throw IOException("truncated"); return b[pos++].toInt() and 0xFF }
        fun length(): Int {
            val first = byte()
            if (first < 0x80) return first
            val n = first and 0x7F
            if (n == 0 || n > 3) throw IOException("bad length")
            var len = 0
            repeat(n) { len = (len shl 8) or byte() }
            return len
        }
        /** Reads tag and length, returns the tag and a reader over the content. */
        fun tlv(): Pair<Int, Reader> {
            val tag = byte()
            val len = length()
            if (len > end - pos) throw IOException("truncated")
            return tag to Reader(b, pos, pos + len).also { pos += len }
        }
        fun rest() = b.copyOfRange(pos, end)
        val more get() = pos < end
    }

    private fun Reader.long(signed: Boolean): Long {
        val bytes = rest()
        if (bytes.isEmpty() || bytes.size > 9) throw IOException("bad integer")
        var v = if (signed && bytes[0] < 0) -1L else 0L
        bytes.forEach { v = (v shl 8) or (it.toLong() and 0xFF) }
        return v
    }

    private fun Reader.oid(): String {
        val bytes = rest()
        if (bytes.isEmpty()) throw IOException("empty OID")
        val arcs = mutableListOf<Long>()
        var cur = 0L
        for (x in bytes) {
            cur = (cur shl 7) or (x.toLong() and 0x7F)
            if (x >= 0) { arcs += cur; cur = 0 }
        }
        val first = arcs[0]
        val head = if (first < 40) listOf(0L, first) else if (first < 80) listOf(1L, first - 40) else listOf(2L, first - 80)
        return (head + arcs.drop(1)).joinToString(".")
    }

    private fun value(tag: Int, r: Reader): SnmpValue = when (tag) {
        INTEGER -> SnmpValue.Int32(r.long(true))
        OCTETS -> SnmpValue.Str(r.rest())
        NULL -> SnmpValue.Null
        OID -> SnmpValue.Oid(r.oid())
        0x40 -> SnmpValue.Ip(r.rest().joinToString(".") { (it.toInt() and 0xFF).toString() })
        0x41 -> SnmpValue.Counter32(r.long(false))
        0x42 -> SnmpValue.Gauge32(r.long(false))
        0x43 -> SnmpValue.TimeTicks(r.long(false))
        0x46 -> SnmpValue.Counter64(r.rest().fold(0UL) { a, x -> (a shl 8) or (x.toULong() and 0xFFUL) })
        0x80 -> SnmpValue.NoSuchObject
        0x81 -> SnmpValue.NoSuchInstance
        0x82 -> SnmpValue.EndOfMibView
        else -> SnmpValue.Other(tag, r.rest())
    }

    /** Parses a v1/v2c message; throws [IOException] for anything malformed. */
    fun decode(data: ByteArray): SnmpMessage {
        try {
            val (t0, msg) = Reader(data).tlv()
            if (t0 != SEQUENCE) throw IOException("not an SNMP message")
            val version = msg.tlv().second.long(true).toInt()
            val community = String(msg.tlv().second.rest(), Charsets.ISO_8859_1)
            val (pduType, pdu) = msg.tlv()
            val id = pdu.tlv().second.long(true).toInt()
            val status = pdu.tlv().second.long(true).toInt()
            val index = pdu.tlv().second.long(true).toInt()
            val (_, list) = pdu.tlv()
            val binds = mutableListOf<VarBind>()
            while (list.more) {
                val (_, bind) = list.tlv()
                val oid = bind.tlv().second.oid()
                val (vt, vr) = bind.tlv()
                binds += VarBind(oid, value(vt, vr))
            }
            return SnmpMessage(version, community, pduType, id, status, index, binds)
        } catch (e: IndexOutOfBoundsException) {
            throw IOException("malformed message")
        }
    }

    // ---- names and display

    private val NAMES = mapOf(
        "1.3.6.1.2.1.1.1" to "sysDescr", "1.3.6.1.2.1.1.2" to "sysObjectID", "1.3.6.1.2.1.1.3" to "sysUpTime",
        "1.3.6.1.2.1.1.4" to "sysContact", "1.3.6.1.2.1.1.5" to "sysName", "1.3.6.1.2.1.1.6" to "sysLocation",
        "1.3.6.1.2.1.1.7" to "sysServices", "1.3.6.1.2.1.2.1" to "ifNumber",
        "1.3.6.1.2.1.2.2.1.1" to "ifIndex", "1.3.6.1.2.1.2.2.1.2" to "ifDescr", "1.3.6.1.2.1.2.2.1.3" to "ifType",
        "1.3.6.1.2.1.2.2.1.4" to "ifMtu", "1.3.6.1.2.1.2.2.1.5" to "ifSpeed", "1.3.6.1.2.1.2.2.1.6" to "ifPhysAddress",
        "1.3.6.1.2.1.2.2.1.7" to "ifAdminStatus", "1.3.6.1.2.1.2.2.1.8" to "ifOperStatus", "1.3.6.1.2.1.2.2.1.9" to "ifLastChange",
        "1.3.6.1.2.1.2.2.1.10" to "ifInOctets", "1.3.6.1.2.1.2.2.1.11" to "ifInUcastPkts", "1.3.6.1.2.1.2.2.1.13" to "ifInDiscards",
        "1.3.6.1.2.1.2.2.1.14" to "ifInErrors", "1.3.6.1.2.1.2.2.1.16" to "ifOutOctets", "1.3.6.1.2.1.2.2.1.17" to "ifOutUcastPkts",
        "1.3.6.1.2.1.2.2.1.19" to "ifOutDiscards", "1.3.6.1.2.1.2.2.1.20" to "ifOutErrors",
    )

    /** "sysDescr.0" for a known OID (the part after the longest known prefix is kept as suffix), else the OID itself. */
    fun name(oid: String): String {
        var p = oid
        while (true) {
            NAMES[p]?.let { return it + oid.removePrefix(p) }
            val dot = p.lastIndexOf('.')
            if (dot < 0) return oid
            p = p.substring(0, dot)
        }
    }

    fun isUnder(oid: String, base: String) = oid == base || oid.startsWith("$base.")

    /** Numeric order of OIDs, to stop a walk that does not advance. */
    fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.toLongOrNull() ?: 0 }
        val y = b.split('.').map { it.toLongOrNull() ?: 0 }
        for (i in 0 until minOf(x.size, y.size)) if (x[i] != y[i]) return x[i].compareTo(y[i])
        return x.size.compareTo(y.size)
    }

    private val STATUS = mapOf(1L to "up", 2L to "down", 3L to "testing", 4L to "unknown", 5L to "dormant", 6L to "notPresent", 7L to "lowerLayerDown")

    fun format(oid: String, v: SnmpValue): String = when (v) {
        is SnmpValue.Int32 -> name(oid).let { if (it.startsWith("ifAdminStatus") || it.startsWith("ifOperStatus")) "${STATUS[v.v] ?: "?"} (${v.v})" else v.v.toString() }
        is SnmpValue.Str -> text(v.bytes)
        SnmpValue.Null -> "NULL"
        is SnmpValue.Oid -> v.oid
        is SnmpValue.Ip -> v.address
        is SnmpValue.Counter32 -> v.v.toString()
        is SnmpValue.Gauge32 -> v.v.toString()
        is SnmpValue.TimeTicks -> uptime(v.v)
        is SnmpValue.Counter64 -> v.v.toString()
        SnmpValue.NoSuchObject -> "noSuchObject"
        SnmpValue.NoSuchInstance -> "noSuchInstance"
        SnmpValue.EndOfMibView -> "endOfMibView"
        is SnmpValue.Other -> v.bytes.joinToString(" ") { "%02X".format(it) }
    }

    /** Printable text, otherwise hex (a MAC address in ifPhysAddress, for example). */
    private fun text(b: ByteArray): String {
        val s = String(b, Charsets.UTF_8)
        return if (s.none { it.isISOControl() && it != '\n' } && s.none { it == '�' }) s else b.joinToString(":") { "%02X".format(it) }
    }

    /** TimeTicks are hundredths of a second. */
    fun uptime(ticks: Long): String {
        val s = ticks / 100
        return "%dd %02d:%02d:%02d".format(s / 86_400, s / 3_600 % 24, s / 60 % 60, s % 60)
    }
}
