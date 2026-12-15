package de.jamdevlab.noduslux.net

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import de.jamdevlab.noduslux.core.ModuleProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume

/**
 * The DevKit's USB-serial bridge: minimal drivers for CP210x, CH34x and standard CDC-ACM chips
 * (CH9102, CH343, native USB of newer ESP32s), 8N1.
 * shortcut: two hand-written chip drivers, no FTDI; switch to usb-serial-for-android if a board misbehaves.
 */
class UsbSerial private constructor(
    private val usb: UsbManager,
    private val device: UsbDevice,
    private val conn: UsbDeviceConnection,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
    private val iface: Int,
    private val chip: Chip,
    /** "CP210x 10C4:EA60", shown with errors so a failing board can be identified. */
    val description: String,
) {
    enum class Chip { CP210X, CH34X, CDC }

    val packetSize get() = input.maxPacketSize.coerceAtLeast(64)

    fun setBaud(baud: Int) = when (chip) {
        Chip.CP210X -> out(0x1E, 0, iface, byteArrayOf(baud.toByte(), (baud shr 8).toByte(), (baud shr 16).toByte(), (baud shr 24).toByte()))
        Chip.CH34X -> {
            val (a, b) = ModuleProtocol.ch34xBaud(baud)
            out(0x9A, 0x1312, a)
            out(0x9A, 0x0F2C, b)
        }
        // SET_LINE_CODING: baud, 1 stop bit, no parity, 8 data bits
        Chip.CDC -> classOut(0x20, 0, byteArrayOf(baud.toByte(), (baud shr 8).toByte(), (baud shr 16).toByte(), (baud shr 24).toByte(), 0, 0, 8))
    }

    /** DTR and RTS. On ESP32 DevKits they drive GPIO0 and EN, so only the flasher touches them. */
    fun setLines(dtr: Boolean, rts: Boolean) = when (chip) {
        Chip.CP210X -> out(0x07, 0x300 or (if (dtr) 1 else 0) or (if (rts) 2 else 0), iface) // SET_MHS with both masks
        Chip.CH34X -> out(0xA4, ((if (dtr) 1 shl 5 else 0) or (if (rts) 1 shl 6 else 0)).inv() and 0xFFFF, 0) // active low
        Chip.CDC -> classOut(0x22, (if (dtr) 1 else 0) or (if (rts) 2 else 0)) // SET_CONTROL_LINE_STATE
    }

    fun write(bytes: ByteArray) {
        var off = 0
        var retried = false
        while (off < bytes.size) {
            val start = SystemClock.elapsedRealtime()
            val n = conn.bulkTransfer(output, bytes, off, minOf(bytes.size - off, 16_384), 2_000)
            if (n > 0) { off += n; continue }
            if (!retried) { retried = true; continue }
            // The details tell a cable/power problem (board gone) from a chip that refuses data (slow) or a wrong endpoint (fast).
            val gone = usb.deviceList.values.none { it.deviceName == device.deviceName }
            throw IOException(if (gone) "usb_lost" else "usb_write_${n}_${SystemClock.elapsedRealtime() - start}ms_ep%02x".format(output.address))
        }
    }

    /** Bytes read, 0 or less on timeout or error. */
    fun read(buf: ByteArray, timeoutMs: Int): Int = conn.bulkTransfer(input, buf, buf.size, timeoutMs)

    fun close() = conn.close()

    private fun out(request: Int, value: Int, index: Int, data: ByteArray? = null) {
        if (conn.controlTransfer(0x41, request, value, index, data, data?.size ?: 0, 1_000) < 0) throw IOException("usb_init")
    }

    /** CDC class request to the communication interface ([iface] holds its number for CDC). */
    private fun classOut(request: Int, value: Int, data: ByteArray? = null) {
        if (conn.controlTransfer(0x21, request, value, iface, data, data?.size ?: 0, 1_000) < 0) throw IOException("usb_init")
    }

    private fun initCp210x() {
        out(0x00, 0x0001, iface) // IFC_ENABLE
        out(0x03, 0x0800, iface) // SET_LINE_CTL: 8 data bits, no parity, 1 stop bit
        // SET_FLOW: no CTS/DSR handshake, no XON/XOFF; DTR and RTS static so SET_MHS drives them.
        // Without it a chip configured for CTS handshake holds every byte, as CTS is unconnected on DevKits.
        out(0x13, 0, iface, ByteArray(16).also { it[0] = 0x01; it[4] = 0x40 })
        setBaud(115_200)
    }

    private fun initCh34x() {
        val probe = ByteArray(2)
        fun read(request: Int, value: Int) { conn.controlTransfer(0xC0, request, value, 0, probe, 2, 1_000) }
        // Init sequence of the CH34x as the Linux driver and usb-serial-for-android do it.
        read(0x5F, 0)
        out(0xA1, 0, 0)
        setBaud(115_200)
        read(0x95, 0x2518)
        out(0x9A, 0x2518, 0xC3) // 8N1, RX and TX on
        read(0x95, 0x0706)
        out(0xA1, 0x501F, 0xD90A)
        setBaud(115_200)
    }

    companion object {
        private const val VID_SILABS = 0x10C4 // CP2102, CP2104
        private const val VID_WCH = 0x1A86 // CH340, CH341
        private const val ACTION_PERMISSION = "de.jamdevlab.noduslux.USB_PERMISSION"

        fun find(context: Context): UsbDevice? =
            context.getSystemService(UsbManager::class.java)?.deviceList?.values?.firstOrNull { it.vendorId == VID_SILABS || it.vendorId == VID_WCH || dataInterface(it) != null }

        private fun dataInterface(device: UsbDevice) =
            (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA }

        private fun ids(device: UsbDevice) = "%04X:%04X".format(device.vendorId, device.productId)

        /** Asks for USB access (the system shows a dialog), then sets up the chip at 115200 baud. */
        suspend fun open(context: Context, device: UsbDevice): UsbSerial {
            val usb = context.getSystemService(UsbManager::class.java) ?: throw IOException("usb_none")
            if (!usb.hasPermission(device) && !requestPermission(context, usb, device)) throw IOException("usb_denied")
            return withContext(Dispatchers.IO) {
                // CH9102 and CH343 share the WCH vendor id with the CH340 but are standard CDC-ACM devices.
                val data = dataInterface(device)
                val chip = when {
                    data != null -> Chip.CDC
                    device.vendorId == VID_SILABS -> Chip.CP210X
                    else -> Chip.CH34X
                }
                val description = "$chip ${ids(device)}"
                val iface = data ?: device.getInterface(0)
                val conn = usb.openDevice(device) ?: throw IOException("usb_open")
                // CDC: class requests go to the communication interface, data flows on the data interface.
                val control = if (chip == Chip.CDC) (0 until device.interfaceCount).map { device.getInterface(it) }
                    .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_COMM } else null
                if ((control != null && !conn.claimInterface(control, true)) || !conn.claimInterface(iface, true)) {
                    conn.close(); throw IOException("usb_open")
                }
                val endpoints = (0 until iface.endpointCount).map { iface.getEndpoint(it) }.filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
                val input = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
                val output = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
                if (input == null || output == null) { conn.close(); throw IOException("usb_open") }
                val serial = UsbSerial(usb, device, conn, input, output, control?.id ?: iface.id, chip, description)
                try {
                    when (chip) {
                        Chip.CP210X -> serial.initCp210x()
                        Chip.CH34X -> serial.initCh34x()
                        Chip.CDC -> serial.setBaud(115_200)
                    }
                } catch (e: IOException) {
                    conn.close(); throw e
                }
                serial
            }
        }

        private suspend fun requestPermission(context: Context, usb: UsbManager, device: UsbDevice): Boolean =
            suspendCancellableCoroutine { cont ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, intent: Intent) {
                        context.unregisterReceiver(this)
                        if (cont.isActive) cont.resume(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                    }
                }
                ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
                cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
                // Explicit and mutable: the system adds the result extras to this intent.
                val intent = Intent(ACTION_PERMISSION).setPackage(context.packageName)
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                usb.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
            }
    }
}
