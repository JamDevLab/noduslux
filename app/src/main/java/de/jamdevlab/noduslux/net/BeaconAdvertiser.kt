package de.jamdevlab.noduslux.net

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import de.jamdevlab.noduslux.core.BeaconFrames

/** What to put on air: iBeacon manufacturer data or an Eddystone service-data frame. */
sealed interface BeaconPayload {
    class IBeacon(val data: ByteArray) : BeaconPayload
    class Eddystone(val frame: ByteArray) : BeaconPayload
}

/** Sends one non-connectable advertisement until [stop]. Callers hold BLUETOOTH_ADVERTISE (31+) first. */
class BeaconAdvertiser(context: Context) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var callback: AdvertiseCallback? = null

    val isEnabled get() = adapter?.isEnabled == true

    /** False on phones whose Bluetooth chip cannot advertise. */
    val isSupported get() = adapter?.bluetoothLeAdvertiser != null

    /** [onResult] gets null on success or the Android error code (see [AdvertiseCallback]). */
    @SuppressLint("MissingPermission")
    fun start(payload: BeaconPayload, onResult: (Int?) -> Unit) {
        val advertiser = adapter?.bluetoothLeAdvertiser ?: return onResult(AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED)
        stop()
        val data = AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false).apply {
            when (payload) {
                is BeaconPayload.IBeacon -> addManufacturerData(BeaconFrames.APPLE_COMPANY_ID, payload.data)
                is BeaconPayload.Eddystone -> {
                    val uuid = ParcelUuid.fromString(BeaconFrames.EDDYSTONE_UUID)
                    addServiceUuid(uuid); addServiceData(uuid, payload.frame)
                }
            }
        }.build()
        val settings = AdvertiseSettings.Builder().setConnectable(false).setTimeout(0)
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build()
        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) = onResult(null)
            override fun onStartFailure(errorCode: Int) { callback = null; onResult(errorCode) }
        }
        callback = cb
        try { advertiser.startAdvertising(settings, data, cb) } catch (e: SecurityException) { callback = null; onResult(-1) }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val cb = callback ?: return
        callback = null
        runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) }
    }
}
