package de.jamdevlab.noduslux.net

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID

data class GattCharInfo(val uuid: String, val props: Int, val descriptors: List<String>)
data class GattServiceInfo(val uuid: String, val characteristics: List<GattCharInfo>)

/** A characteristic value; [count] grows with every notification. */
class GattValue(val bytes: ByteArray, val count: Int = 1)

/**
 * One GATT connection. Android allows a single operation at a time, so reads, writes and
 * subscriptions go through [op]. Errors are short codes (IOException message) the UI translates.
 */
@SuppressLint("MissingPermission") // The GATT screen asks for BLUETOOTH_CONNECT (Android 12+) first.
class GattClient(
    private val context: Context,
    private val onNotify: (service: String, characteristic: String, value: ByteArray) -> Unit,
    private val onLost: () -> Unit,
) {
    private var gatt: BluetoothGatt? = null
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()
    @Volatile private var pending: CompletableDeferred<ByteArray>? = null
    @Volatile private var closed = false
    @Volatile var mtu = 23
        private set

    private fun finish(status: Int, value: ByteArray = ByteArray(0)) {
        val p = pending ?: return
        if (status == BluetoothGatt.GATT_SUCCESS) p.complete(value) else p.completeExceptionally(IOException("gatt_status_$status"))
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!g.requestMtu(247)) g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ready.completeExceptionally(IOException("gatt_connect"))
                pending?.completeExceptionally(IOException("gatt_lost"))
                g.close()
                if (!closed) onLost()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = value
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) ready.complete(Unit) else ready.completeExceptionally(IOException("gatt_status_$status"))
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) = finish(status, value)

        @Deprecated("Android 12 and older")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) finish(status, c.value ?: ByteArray(0))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = finish(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = finish(status)

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) =
            onNotify(c.service.uuid.toString(), c.uuid.toString(), value)

        @Deprecated("Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) onNotify(c.service.uuid.toString(), c.uuid.toString(), c.value ?: return)
        }
    }

    /** Connects, asks for a larger MTU and discovers the services. */
    suspend fun connect(address: String): List<GattServiceInfo> {
        val device = try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) { null } ?: throw IOException("gatt_connect")
        val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        gatt = g
        try {
            withTimeout(20_000) { ready.await() }
        } catch (e: Throwable) {
            close()
            throw if (e is TimeoutCancellationException) IOException("gatt_connect") else e
        }
        return g.services.map { s ->
            GattServiceInfo(s.uuid.toString(), s.characteristics.map { c ->
                GattCharInfo(c.uuid.toString(), c.properties, c.descriptors.map { it.uuid.toString() })
            })
        }
    }

    private fun characteristic(service: String, char: String): BluetoothGattCharacteristic =
        gatt?.getService(UUID.fromString(service))?.getCharacteristic(UUID.fromString(char)) ?: throw IOException("gatt_lost")

    private suspend fun op(start: () -> Boolean): ByteArray = lock.withLock {
        val p = CompletableDeferred<ByteArray>()
        pending = p
        try {
            if (!start()) throw IOException("gatt_busy")
            try {
                withTimeout(8_000) { p.await() }
            } catch (_: TimeoutCancellationException) {
                throw IOException("gatt_timeout")
            }
        } finally {
            pending = null
        }
    }

    suspend fun read(service: String, char: String): ByteArray {
        val c = characteristic(service, char)
        return op { gatt?.readCharacteristic(c) == true }
    }

    suspend fun write(service: String, char: String, value: ByteArray, noResponse: Boolean) {
        val c = characteristic(service, char)
        val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        op {
            val g = gatt ?: return@op false
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, value, type) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.value = value
                c.writeType = type
                @Suppress("DEPRECATION")
                g.writeCharacteristic(c)
            }
        }
    }

    /** Switches notifications (or indications, when that is all the characteristic offers) on or off. */
    suspend fun subscribe(service: String, char: String, enable: Boolean) {
        val c = characteristic(service, char)
        val cccd = c.getDescriptor(CCCD) ?: throw IOException("gatt_no_cccd")
        gatt?.setCharacteristicNotification(c, enable)
        val value = when {
            !enable -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        op {
            val g = gatt ?: return@op false
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }
    }

    fun close() {
        closed = true
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    private companion object {
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
