package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SnmpTest {
    private fun hex(s: String) = s.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun getRequestMatchesKnownBytes() {
        val bytes = Snmp.request(Snmp.V1, "public", Snmp.GET, 1, listOf("1.3.6.1.2.1.1.1.0"))
        assertArrayEquals(
            hex("30 26 02 01 00 04 06 70 75 62 6c 69 63 A0 19 02 01 01 02 01 00 02 01 00 30 0E 30 0C 06 08 2B 06 01 02 01 01 01 00 05 00"),
            bytes,
        )
    }

    @Test fun decodesResponse() {
        val m = Snmp.decode(hex(
            "30 3B 02 01 01 04 06 70 75 62 6c 69 63 A2 2E 02 01 05 02 01 00 02 01 00 30 23 " +
                "30 11 06 08 2B 06 01 02 01 01 01 00 04 05 4C 69 6E 75 78 " +
                "30 0E 06 08 2B 06 01 02 01 01 03 00 43 02 01 F4",
        ))
        assertEquals(Snmp.V2C, m.version); assertEquals("public", m.community)
        assertEquals(Snmp.RESPONSE, m.pduType); assertEquals(5, m.requestId); assertEquals(0, m.errorStatus)
        assertEquals("1.3.6.1.2.1.1.1.0", m.varbinds[0].oid)
        assertEquals("Linux", Snmp.format(m.varbinds[0].oid, m.varbinds[0].value))
        assertEquals(SnmpValue.TimeTicks(500), m.varbinds[1].value)
        assertEquals("0d 00:00:05", Snmp.format(m.varbinds[1].oid, m.varbinds[1].value))
    }

    @Test fun getNextAndOidWithLargeArc() {
        // 1.3.6.1.4.1.2680: 2680 = 0x94 0x78 in base 128
        assertArrayEquals(hex("06 07 2B 06 01 04 01 94 78"), Snmp.encodeOid("1.3.6.1.4.1.2680"))
        val m = Snmp.decode(Snmp.request(Snmp.V2C, "c", Snmp.GET_NEXT, 77, listOf("1.3.6.1.2.1.1")))
        assertEquals(Snmp.GET_NEXT, m.pduType); assertEquals(77, m.requestId)
        assertEquals(VarBind("1.3.6.1.2.1.1", SnmpValue.Null), m.varbinds.single())
    }

    @Test fun requestRoundTripWithLongRequestId() {
        val m = Snmp.decode(Snmp.request(Snmp.V2C, "public", Snmp.GET, 123_456_789, listOf("1.3.6.1.2.1.1.5.0", "1.3.6.1.2.1.1.6.0")))
        assertEquals(123_456_789, m.requestId); assertEquals(2, m.varbinds.size)
    }

    private fun single(valueTlv: String): SnmpValue {
        // wraps one value TLV into a response varbind of 1.3.6.1.2.1.1.1.0 (the OID is 10 bytes)
        val v = hex(valueTlv)
        val bind = hex("06 08 2B 06 01 02 01 01 01 00") + v
        fun tlv(tag: Int, b: ByteArray) = byteArrayOf(tag.toByte(), b.size.toByte()) + b
        val pdu = tlv(0xA2, hex("02 01 01 02 01 00 02 01 00") + tlv(0x30, tlv(0x30, bind)))
        return Snmp.decode(tlv(0x30, hex("02 01 00 04 01 63") + pdu)).varbinds.single().value
    }

    @Test fun decodesAllValueTypes() {
        assertEquals(SnmpValue.Int32(-1), single("02 01 FF"))
        assertEquals(SnmpValue.Int32(256), single("02 02 01 00"))
        assertEquals(SnmpValue.Counter32(4_294_967_295), single("41 05 00 FF FF FF FF"))
        assertEquals(SnmpValue.Gauge32(1_000_000_000), single("42 04 3B 9A CA 00"))
        assertEquals(SnmpValue.Counter64(ULong.MAX_VALUE), single("46 08 FF FF FF FF FF FF FF FF"))
        assertEquals(SnmpValue.Ip("192.0.2.7"), single("40 04 C0 00 02 07"))
        assertEquals(SnmpValue.Oid("1.3.6.1.4.1.2680"), single("06 07 2B 06 01 04 01 94 78"))
        assertEquals(SnmpValue.Null, single("05 00"))
        assertEquals(SnmpValue.NoSuchObject, single("80 00"))
        assertEquals(SnmpValue.NoSuchInstance, single("81 00"))
        assertEquals(SnmpValue.EndOfMibView, single("82 00"))
    }

    @Test fun malformedInputThrows() {
        for (bad in listOf("", "30", "30 10 02 01", "04 01 41", "30 05 02 01 00 04 01")) {
            try { Snmp.decode(if (bad.isEmpty()) ByteArray(0) else hex(bad)); throw AssertionError("expected IOException for '$bad'") } catch (_: IOException) {}
        }
    }

    @Test fun namesAndFormats() {
        assertEquals("sysDescr.0", Snmp.name("1.3.6.1.2.1.1.1.0"))
        assertEquals("ifOperStatus.3", Snmp.name("1.3.6.1.2.1.2.2.1.8.3"))
        assertEquals("1.3.6.1.4.1.9.1", Snmp.name("1.3.6.1.4.1.9.1"))
        assertEquals("up (1)", Snmp.format("1.3.6.1.2.1.2.2.1.8.1", SnmpValue.Int32(1)))
        assertEquals("1d 00:01:01", Snmp.uptime(8_646_100))
        assertEquals("00:1A:2B:3C:4D:5E", Snmp.format("1.3.6.1.2.1.2.2.1.6.1", SnmpValue.Str(byteArrayOf(0, 0x1A, 0x2B, 0x3C, 0x4D, 0x5E))))
        assertTrue(Snmp.isUnder("1.3.6.1.2.1.1.1.0", "1.3.6.1.2.1.1")); assertTrue(!Snmp.isUnder("1.3.6.1.2.1.10", "1.3.6.1.2.1.1"))
        assertTrue(Snmp.compare("1.3.6.1.2.1.2", "1.3.6.1.2.1.10") < 0)
    }
}
