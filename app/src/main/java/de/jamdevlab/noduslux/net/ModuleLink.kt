package de.jamdevlab.noduslux.net

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import de.jamdevlab.noduslux.core.LineAssembler
import de.jamdevlab.noduslux.core.ModuleProtocol
import de.jamdevlab.noduslux.core.ModuleMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A connection to the ESP32 module: lines in, lines out (protocol/README.md). */
interface ModuleLink {
    /** Received lines; closed when the link drops. */
    val lines: Channel<String>
    suspend fun send(line: String)
    fun close()
}

enum class LinkKind { USB, BLE }

/** USB: lines over the DevKit's USB-serial bridge (see [UsbSerial]). DTR/RTS stay untouched: they would reset the board. */
class UsbModuleLink(private val serial: UsbSerial) : ModuleLink {
    override val lines = Channel<String>(Channel.UNLIMITED)
    @Volatile private var open = true

    init {
        thread(name = "usb-module", isDaemon = true) {
            val asm = LineAssembler()
            val buf = ByteArray(serial.packetSize)
            var quickFails = 0
            while (open) {
                val t = System.nanoTime()
                val n = serial.read(buf, 200)
                if (n > 0) { quickFails = 0; asm.feed(buf, n).forEach { lines.trySend(it) } }
                // A timeout takes 200 ms; failing at once again and again means the cable was pulled.
                else if (n < 0 && System.nanoTime() - t < 20_000_000 && ++quickFails > 50) break
            }
            lines.close()
        }
    }

    override suspend fun send(line: String) = withContext(Dispatchers.IO) { serial.write(line.encodeToByteArray()) }

    override fun close() {
        open = false
        serial.close()
    }
}

/** BLE: Nordic UART Service of the module (UUIDs in protocol/README.md). */
@SuppressLint("MissingPermission") // The module screen asks for BLUETOOTH_SCAN and BLUETOOTH_CONNECT first.
class BleModuleLink private constructor(private val gatt: BluetoothGatt, private val rx: BluetoothGattCharacteristic, private val mtu: Int, override val lines: Channel<String>, private val writes: Channel<Boolean>) : ModuleLink {
    private val lock = Mutex()

    override suspend fun send(line: String) = lock.withLock {
        for (chunk in ModuleProtocol.chunks(line, mtu - 3)) {
            val started = if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(rx, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                rx.value = chunk
                rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(rx)
            }
            // One write at a time: Android drops a write started before the last one finished.
            if (!started || withTimeoutOrNull(5_000) { writes.receive() } != true) throw IOException("ble_write")
        }
    }

    override fun close() {
        gatt.disconnect()
        gatt.close()
        lines.close()
    }

    companion object {
        val SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        private val RX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        private val TX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** GATT insufficient authentication and encryption, and Android's own GATT_AUTH_FAIL. */
        private val NOT_PAIRED = setOf(BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION, 0x89)
        private const val POLL_MS = 500L

        /** The nearest module advertising the service, within [timeoutMs]. */
        suspend fun find(context: Context, timeoutMs: Long = 10_000): BluetoothDevice? {
            val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return null
            val found = CompletableDeferred<BluetoothDevice>()
            val callback = object : ScanCallback() {
                override fun onScanResult(type: Int, result: ScanResult) { found.complete(result.device) }
                override fun onScanFailed(errorCode: Int) { found.completeExceptionally(IOException("ble_scan")) }
            }
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                callback,
            )
            return try {
                withTimeoutOrNull(timeoutMs) { found.await() }
            } finally {
                runCatching { scanner.stopScan(callback) }
            }
        }

        suspend fun open(context: Context, device: BluetoothDevice): BleModuleLink {
            val lines = Channel<String>(Channel.UNLIMITED)
            val writes = Channel<Boolean>(Channel.CONFLATED)
            val ready = CompletableDeferred<Pair<BluetoothGattCharacteristic, Int>>()
            val asm = LineAssembler()
            var mtu = 23
            val refused = AtomicBoolean(false)
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) g.requestMtu(247)
                    else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        ready.completeExceptionally(IOException("ble_connect"))
                        lines.close()
                        g.close()
                    }
                }

                override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) {
                    if (status == BluetoothGatt.GATT_SUCCESS) mtu = value
                    g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) // short intervals: an update sends about 1 MB
                    g.discoverServices()
                }

                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                    val service = g.getService(SERVICE)
                    val rx = service?.getCharacteristic(RX)
                    val tx = service?.getCharacteristic(TX)
                    val cccd = tx?.getDescriptor(CCCD)
                    if (rx == null || tx == null || cccd == null) { ready.completeExceptionally(IOException("ble_service")); return }
                    subscribe(g, tx, cccd)
                }

                override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
                    val rx = g.getService(SERVICE)?.getCharacteristic(RX)
                    if (status == BluetoothGatt.GATT_SUCCESS && rx != null) ready.complete(rx to mtu)
                    else if (status in NOT_PAIRED) refused.set(true)
                    else ready.completeExceptionally(IOException("ble_service"))
                }

                override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                    writes.trySend(status == BluetoothGatt.GATT_SUCCESS)
                }

                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                    synchronized(asm) { asm.feed(value).forEach { lines.trySend(it) } }
                }

                @Deprecated("Android 12 and older")
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                    @Suppress("DEPRECATION")
                    if (Build.VERSION.SDK_INT < 33) synchronized(asm) { asm.feed(c.value ?: return).forEach { lines.trySend(it) } }
                }
            }
            val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            val (rx, size) = try {
                awaitReady(device, gatt, ready, refused)
            } catch (e: Throwable) {
                gatt.disconnect(); gatt.close()
                throw e
            }
            return BleModuleLink(gatt, rx, size, lines, writes)
        }

        private fun subscribe(g: BluetoothGatt, tx: BluetoothGattCharacteristic, cccd: BluetoothGattDescriptor) {
            g.setCharacteristicNotification(tx, true)
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }

        /**
         * Waits for the subscription. Firmware 0.4.0 and newer refuses it until the phone is paired. Most Android versions
         * then ask for the PIN and repeat the write themselves; the others report the refusal and it is repeated here.
         */
        private suspend fun awaitReady(
            device: BluetoothDevice, gatt: BluetoothGatt, ready: CompletableDeferred<Pair<BluetoothGattCharacteristic, Int>>, refused: AtomicBoolean,
        ): Pair<BluetoothGattCharacteristic, Int> {
            var pairing = false
            var waited = 0L
            while (true) {
                try {
                    withTimeoutOrNull(POLL_MS) { ready.await() }?.let { return it }
                } catch (e: IOException) {
                    throw if (pairing) IOException("ble_pair") else e
                }
                waited += POLL_MS
                val bond = device.bondState
                if (bond == BluetoothDevice.BOND_BONDING) pairing = true
                else if (pairing && bond == BluetoothDevice.BOND_NONE) throw IOException("ble_pair") // wrong PIN or cancelled
                else if (refused.getAndSet(false)) {
                    pairing = true
                    if (bond == BluetoothDevice.BOND_NONE) { if (!device.createBond()) throw IOException("ble_pair") }
                    else gatt.getService(SERVICE)?.getCharacteristic(TX)?.let { tx -> tx.getDescriptor(CCCD)?.let { subscribe(gatt, tx, it) } }
                }
                if (waited >= if (pairing) 60_000 else 15_000) throw IOException(if (pairing) "ble_pair" else "ble_connect")
            }
        }
    }
}

/** Matches replies to requests by id and hands the events of the running command to its callback. */
class ModuleClient(private val link: ModuleLink, scope: CoroutineScope) {
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<ModuleMessage.Reply>>()
    @Volatile private var onEvent: ((ModuleMessage.Event) -> Unit)? = null

    /** Completes when the link drops. */
    val closed = CompletableDeferred<Unit>()

    init {
        scope.launch {
            for (line in link.lines) when (val m = ModuleProtocol.parse(line)) {
                is ModuleMessage.Reply -> pending.remove(m.id)?.complete(m)
                is ModuleMessage.Event -> onEvent?.invoke(m)
                null -> Unit // boot log
            }
            pending.values.forEach { it.completeExceptionally(IOException("closed")) }
            closed.complete(Unit)
        }
    }

    suspend fun call(cmd: String, args: Map<String, Any?> = emptyMap(), timeoutMs: Long = 5_000, events: ((ModuleMessage.Event) -> Unit)? = null): ModuleMessage.Reply {
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<ModuleMessage.Reply>()
        pending[id] = reply
        if (events != null) onEvent = events
        try {
            link.send(ModuleProtocol.request(id, cmd, args))
            return try {
                withTimeout(timeoutMs) { reply.await() }
            } catch (_: TimeoutCancellationException) {
                throw IOException("timeout")
            }
        } finally {
            pending.remove(id)
            if (events != null) onEvent = null
        }
    }

    fun close() = link.close()
}
