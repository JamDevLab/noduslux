package de.jamdevlab.noduslux.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.GattFormat
import de.jamdevlab.noduslux.net.GattClient
import de.jamdevlab.noduslux.net.GattServiceInfo
import de.jamdevlab.noduslux.net.GattValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

enum class GattState { IDLE, CONNECTING, CONNECTED, FAILED }

/** Key of a characteristic in [GattController.values]: "service/characteristic". */
fun gattKey(service: String, char: String) = "$service/$char"

/** Connects to the device chosen on the BLE screen. Leaving the screen disconnects (see [stop]). */
class GattController(private val scope: CoroutineScope, private val context: Context) : Stoppable {
    var target by mutableStateOf<String?>(null)
    var name by mutableStateOf<String?>(null)
    var state by mutableStateOf(GattState.IDLE)
    /** Error code shown in the status card (connection) or under the controls (last operation). */
    var error by mutableStateOf<String?>(null)
    var mtu by mutableIntStateOf(23)
    var services by mutableStateOf<List<GattServiceInfo>>(emptyList())
    var values by mutableStateOf<Map<String, GattValue>>(emptyMap())
    var subscribed by mutableStateOf<Set<String>>(emptySet())
    var expanded by mutableStateOf<String?>(null)
    var writeInput by mutableStateOf("")
    var writeAsHex by mutableStateOf(true)
    var busy by mutableStateOf(false)
        private set
    private var client: GattClient? = null
    private var job: Job? = null

    fun connect() {
        val address = target ?: return
        if (state == GattState.CONNECTING || state == GattState.CONNECTED) return
        reset()
        state = GattState.CONNECTING
        val c = GattClient(
            context,
            onNotify = { s, ch, v -> scope.launch { val k = gattKey(s, ch); values = values + (k to GattValue(v, (values[k]?.count ?: 0) + 1)) } },
            onLost = { scope.launch { if (state == GattState.CONNECTED || state == GattState.CONNECTING) { state = GattState.FAILED; error = "gatt_lost" } } },
        )
        client = c
        job = scope.launch {
            try {
                services = c.connect(address)
                mtu = c.mtu
                state = GattState.CONNECTED
            } catch (e: IOException) {
                state = GattState.FAILED; error = e.message
            } catch (e: SecurityException) {
                state = GattState.FAILED; error = "gatt_connect"
            }
        }
    }

    fun toggle(key: String) { expanded = if (expanded == key) null else key; writeInput = ""; error = null }

    fun read(service: String, char: String) = operation { values = values + (gattKey(service, char) to GattValue(client!!.read(service, char))) }

    fun subscribe(service: String, char: String, on: Boolean) = operation {
        client!!.subscribe(service, char, on)
        val k = gattKey(service, char)
        subscribed = if (on) subscribed + k else subscribed - k
    }

    /** Writes the input as hex bytes or UTF-8 text. */
    fun write(service: String, char: String, noResponse: Boolean) {
        val bytes = if (writeAsHex) GattFormat.fromHex(writeInput) else writeInput.takeIf { it.isNotEmpty() }?.toByteArray()
        if (bytes == null) { error = "gatt_hex"; return }
        operation { client!!.write(service, char, bytes, noResponse) }
    }

    private fun operation(block: suspend () -> Unit) {
        if (busy || state != GattState.CONNECTED) return
        busy = true; error = null
        scope.launch {
            try { block() } catch (e: IOException) { error = e.message } catch (e: SecurityException) { error = "gatt_connect" } finally { busy = false }
        }
    }

    private fun reset() {
        job?.cancel(); client?.close(); client = null
        state = GattState.IDLE; error = null; services = emptyList(); values = emptyMap(); subscribed = emptySet(); expanded = null; writeInput = ""; busy = false
    }

    override fun stop() = reset()
}
