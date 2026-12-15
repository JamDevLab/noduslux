package de.jamdevlab.noduslux.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class SlipAndLoaderTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun slipEscapesAndSkipsBootText() {
        val packet = bytes(0x01, 0xC0, 0xDB, 0x02)
        val framed = Slip.encode(packet)
        assertArrayEquals(bytes(0xC0, 0x01, 0xDB, 0xDC, 0xDB, 0xDD, 0x02, 0xC0), framed)
        val dec = Slip.Decoder()
        val noise = "rst:0x1 (POWERON_RESET)\r\nwaiting for download\r\n".encodeToByteArray()
        val got = (noise + framed + framed).toList().chunked(3).flatMap { dec.feed(it.toByteArray()) }
        assertEquals(2, got.size)
        assertArrayEquals(packet, got[0])
        assertArrayEquals(packet, got[1])
    }

    @Test
    fun packetsMatchEsptool() {
        // esptool: struct.pack("<BBHI", 0x00, op, len(data), chk) + data
        assertArrayEquals(bytes(0, 0x0F, 8, 0, 0, 0, 0, 0, 0x00, 0x08, 0x07, 0, 0, 0, 0, 0), EspLoader.packet(EspLoader.CHANGE_BAUDRATE, EspLoader.changeBaud(460800)))
        assertEquals(36, EspLoader.syncData.size)
        assertEquals(8, EspLoader.spiAttach.size)
        assertEquals(0xEF xor 0x01 xor 0xFF, EspLoader.checksum(bytes(0x01, 0xFF)))
        assertArrayEquals(EspLoader.le32(2048, 2, 0x400, 0x10000), EspLoader.flashBegin(2048, 0x10000))
        assertArrayEquals(EspLoader.le32(1500, 2, 0x400, 0x1000), EspLoader.flashBegin(1500, 0x1000))
    }

    @Test
    fun blocksArePaddedWithFF() {
        val blocks = EspLoader.blocks(ByteArray(1500) { 1 })
        assertEquals(2, blocks.size)
        assertEquals(EspLoader.BLOCK, blocks[1].size)
        assertEquals(1.toByte(), blocks[1][1500 - EspLoader.BLOCK - 1])
        assertEquals(0xFF.toByte(), blocks[1][1500 - EspLoader.BLOCK])
    }

    @Test
    fun repliesAndStatus() {
        val ok = EspLoader.reply(bytes(1, 0x08, 4, 0, 0x12, 0x20, 0x55, 0x55, 0, 0, 0, 0))!!
        assertEquals(EspLoader.SYNC, ok.op)
        assertEquals(0x55552012L, ok.value)
        assertNull(EspLoader.failure(ok))
        val bad = EspLoader.reply(bytes(1, 0x02, 4, 0, 0, 0, 0, 0, 1, 0x05, 0, 0))!!
        assertEquals(0x05, EspLoader.failure(bad))
        assertNull(EspLoader.reply(bytes(0, 0x02, 0, 0, 0, 0, 0, 0)))
        val md5 = "D41D8CD98F00B204E9800998ECF8427E".encodeToByteArray()
        val r = EspLoader.reply(bytes(1, 0x13, 36, 0, 0, 0, 0, 0) + md5 + bytes(0, 0, 0, 0))!!
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", EspLoader.md5Of(r))
        assertNull(EspLoader.failure(r, 32))
    }
}

// Robolectric only for the real org.json.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirmwareBundleTest {
    @Test
    fun parsesManifest() {
        val b = FirmwareBundle.parse("""{"version":"0.1.0","files":[{"offset":"0x1000","file":"bootloader.bin"},{"offset":"0x10000","file":"noduslux.bin"}]}""")
        assertEquals("0.1.0", b.version)
        assertEquals(listOf(0x1000 to "bootloader.bin", 0x10000 to "noduslux.bin"), b.files)
    }
}
