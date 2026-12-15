package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.EspLoader
import de.jamdevlab.noduslux.core.FlashImage
import de.jamdevlab.noduslux.core.Slip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Writes firmware through the ESP32's ROM bootloader, as esptool does without its flasher stub.
 * The ROM cannot be overwritten, so a failed or cancelled write never bricks the board: flash again.
 */
class EspFlasher(private val port: UsbSerial) {
    private val decoder = Slip.Decoder()
    private val frames = ArrayDeque<ByteArray>()
    private val buf = ByteArray(port.packetSize)

    enum class Step { RESET, ERASE, WRITE, VERIFY, RESTART }

    /** [progress]: step and share of all bytes written (0..1). */
    suspend fun flash(images: List<FlashImage>, progress: (Step, Float) -> Unit) = withContext(Dispatchers.IO) {
        progress(Step.RESET, 0f)
        if (!sync()) throw IOException("flash_no_sync")
        command(EspLoader.SPI_ATTACH, EspLoader.spiAttach)
        command(EspLoader.SPI_SET_PARAMS, EspLoader.spiParams)
        // 115200 baud would take over a minute for 1 MB; 460800 is what idf.py flash uses.
        command(EspLoader.CHANGE_BAUDRATE, EspLoader.changeBaud(FAST_BAUD))
        port.setBaud(FAST_BAUD)
        Thread.sleep(50)
        drain()

        val total = images.sumOf { it.bytes.size }.toFloat()
        var done = 0
        for (image in images) {
            progress(Step.ERASE, done / total)
            command(EspLoader.FLASH_BEGIN, EspLoader.flashBegin(image.bytes.size, image.offset), timeoutMs = EspLoader.eraseTimeoutMs(image.bytes.size))
            EspLoader.blocks(image.bytes).forEachIndexed { seq, block ->
                coroutineContext.ensureActive()
                command(EspLoader.FLASH_DATA, EspLoader.flashData(block, seq), EspLoader.checksum(block))
                done += minOf(EspLoader.BLOCK, image.bytes.size - seq * EspLoader.BLOCK)
                progress(Step.WRITE, done / total)
            }
        }
        progress(Step.VERIFY, 1f)
        for (image in images) {
            val reply = command(EspLoader.SPI_FLASH_MD5, EspLoader.md5Request(image.offset, image.bytes.size), timeoutMs = 10_000, dataLength = 32)
            if (EspLoader.md5Of(reply) != md5(image.bytes)) throw IOException("flash_verify")
        }
        progress(Step.RESTART, 1f)
        // Hard reset into the new firmware (EN low, then high, GPIO0 high).
        port.setLines(dtr = false, rts = true)
        Thread.sleep(100)
        port.setLines(dtr = false, rts = false)
        port.setBaud(115_200)
    }

    /** Resets into the download mode and syncs; tries the short and the long reset delay, as esptool does. */
    private fun sync(): Boolean {
        repeat(6) { attempt ->
            // Classic DevKit reset: EN low, then GPIO0 low while EN goes high, then GPIO0 high again.
            port.setLines(dtr = false, rts = true)
            Thread.sleep(100)
            port.setLines(dtr = true, rts = false)
            Thread.sleep(if (attempt % 2 == 0) 50 else 550)
            port.setLines(dtr = false, rts = false)
            drain()
            repeat(5) {
                val start = System.currentTimeMillis()
                send(EspLoader.SYNC, EspLoader.syncData)
                // A sync packet is 46 bytes; if it takes this long the bridge holds data, and retrying only hangs.
                val took = System.currentTimeMillis() - start
                if (took > 1_000) throw IOException("usb_write_stall_${took}ms")
                val deadline = System.currentTimeMillis() + 100
                while (System.currentTimeMillis() < deadline) {
                    val r = next(100)?.let(EspLoader::reply) ?: continue
                    if (r.op == EspLoader.SYNC) {
                        Thread.sleep(100)
                        drain() // the ROM answers a sync several times
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun send(op: Int, data: ByteArray, checksum: Int = 0) = port.write(Slip.encode(EspLoader.packet(op, data, checksum)))

    private fun command(op: Int, data: ByteArray, checksum: Int = 0, timeoutMs: Long = 3_000, dataLength: Int = 0): EspLoader.Reply {
        send(op, data, checksum)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val r = next(deadline - System.currentTimeMillis())?.let(EspLoader::reply) ?: continue
            if (r.op != op) continue
            EspLoader.failure(r, dataLength)?.let { throw IOException("flash_status_%02x_%02x".format(op, it)) }
            return r
        }
        throw IOException("flash_timeout_%02x".format(op))
    }

    private fun next(timeoutMs: Long): ByteArray? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (frames.isEmpty()) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            val n = port.read(buf, left.coerceIn(1, 100).toInt())
            if (n > 0) frames.addAll(decoder.feed(buf, n))
        }
        return frames.removeFirst()
    }

    private fun drain() {
        // Bounded: running firmware that keeps sending (no download mode yet) must not hang the sync loop.
        val deadline = System.currentTimeMillis() + 300
        while (System.currentTimeMillis() < deadline && port.read(buf, 20) > 0) Unit
        frames.clear()
    }

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object { const val FAST_BAUD = 460_800 }
}
