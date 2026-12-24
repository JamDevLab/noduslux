package de.jamdevlab.noduslux.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.jamdevlab.noduslux.core.Mqtt
import de.jamdevlab.noduslux.core.MqttEntry
import de.jamdevlab.noduslux.core.MqttNode
import de.jamdevlab.noduslux.core.MqttTree
import de.jamdevlab.noduslux.core.Snmp
import de.jamdevlab.noduslux.core.SnmpValue
import de.jamdevlab.noduslux.core.VarBind
import de.jamdevlab.noduslux.core.isValidHost
import de.jamdevlab.noduslux.net.DevProbes
import de.jamdevlab.noduslux.net.MqttConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException

data class MqttMessage(val topic: String, val text: String, val hex: Boolean, val retained: Boolean, val time: Long)

class MqttController(scope: CoroutineScope) : JobController(scope) {
    var host by mutableStateOf("")
    var port by mutableStateOf("1883")
    var tls by mutableStateOf(false)
    var user by mutableStateOf("")
    /** Kept in memory only while the screen's controller lives; never written anywhere. */
    var password by mutableStateOf("")
    var topic by mutableStateOf("#")
    var pubTopic by mutableStateOf("")
    var pubPayload by mutableStateOf("")
    var connected by mutableStateOf(false)
        internal set
    var count by mutableIntStateOf(0)
        internal set
    /** Newest first, at most [MAX] kept. */
    var messages by mutableStateOf<List<MqttMessage>>(emptyList())
        internal set
    /** "Baum" view: topics split at '/', see [MqttTree]. [treeVersion] changes with every message. */
    var treeView by mutableStateOf(false)
    var tree = MqttTree()
        private set
    var treeVersion by mutableIntStateOf(0)
        private set
    /** Paths of the open nodes; kept while messages arrive. */
    var expanded by mutableStateOf<Set<String>>(emptySet())
    /** Path of the topic whose last values are shown. */
    var selected by mutableStateOf<String?>(null)
    private var conn: MqttConnection? = null

    fun toggle(node: MqttNode) {
        if (node.hasChildren) expanded = if (node.path in expanded) expanded - node.path else expanded + node.path
        if (node.last != null) selected = if (selected == node.path) null else node.path
    }

    internal fun receive(topic: String, text: String, hex: Boolean, retained: Boolean, time: Long) {
        count++
        messages = (listOf(MqttMessage(topic, text, hex, retained, time)) + messages).take(MAX)
        tree.add(topic, MqttEntry(text, hex, retained, time))
        treeVersion++
    }

    fun start() {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return }
        val p = port.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: run { error = "invalid_port"; return }
        messages = emptyList(); count = 0
        tree = MqttTree(); treeVersion++; expanded = emptySet(); selected = null
        begin {
            try {
                DevProbes.mqtt(
                    target, p, tls, user.trim().ifEmpty { null }, password.ifEmpty { null }, topic.trim().ifEmpty { "#" },
                    onConnected = { conn = it; connected = true },
                    onMessage = { m ->
                        val (text, hex) = Mqtt.display(m.payload)
                        // The screen reads the tree on the main thread, so it may only change there.
                        withContext(Dispatchers.Main) { receive(m.topic, text, hex, m.retain, System.currentTimeMillis()) }
                    },
                )
            } finally { connected = false; conn = null }
        }
    }

    /** Sends the publish field once over the open connection (QoS 0). */
    fun publishOnce() {
        val c = conn ?: run { error = "mqtt_not_connected"; return }
        val t = pubTopic.trim()
        if (t.isEmpty() || t.any { it == '#' || it == '+' }) { error = "mqtt_bad_topic"; return }
        error = null
        scope.launch(Dispatchers.IO) {
            try { c.write(Mqtt.publish(t, pubPayload.toByteArray())) } catch (e: IOException) { error = e.message ?: "io" }
        }
    }

    companion object { const val MAX = 200 }
}

class SnmpController(scope: CoroutineScope) : JobController(scope) {
    var host by mutableStateOf("")
    var community by mutableStateOf("public")
    var v2c by mutableStateOf(true)
    var oid by mutableStateOf("")
    var rows by mutableStateOf<List<VarBind>>(emptyList())
        internal set
    /** True after a run ended, so an empty list can say "nothing found". */
    var finished by mutableStateOf(false)
        private set
    private var nextId = (System.nanoTime() and 0xFFFFFF).toInt()

    private suspend fun ask(target: String, type: Int, oid: String) =
        Snmp.request(if (v2c) Snmp.V2C else Snmp.V1, community, type, ++nextId, listOf(oid)).let { req ->
            try { DevProbes.snmp(target, req) } catch (_: SocketTimeoutException) { throw IOException("snmp_timeout") }
        }.also { if (it.requestId != nextId) throw IOException("snmp_bad_reply") }

    private fun prepare(): String? {
        val target = host.trim()
        if (!isValidHost(target)) { error = "invalid_host"; return null }
        rows = emptyList(); finished = false
        return target
    }

    private fun cleanOid(): String? = oid.trim().removePrefix(".").takeIf { Regex("[0-2](\\.\\d{1,9}){1,40}").matches(it) }
        .also { if (it == null) error = "invalid_oid" }

    fun get() {
        val o = cleanOid() ?: return
        val target = prepare() ?: return
        begin {
            val r = ask(target, Snmp.GET, o)
            if (r.errorStatus != 0) throw IOException("snmp_error_${r.errorStatus}")
            rows = r.varbinds
            finished = true
        }
    }

    /** GETNEXT loop over the subtree [base]; ends at the end of the subtree, at endOfMibView or after [MAX] rows. */
    fun walk(fixed: String? = null) {
        val base = fixed ?: cleanOid() ?: return
        val target = prepare() ?: return
        begin {
            var cur = base
            val found = mutableListOf<VarBind>()
            while (found.size < MAX) {
                val r = ask(target, Snmp.GET_NEXT, cur)
                // v1 answers noSuchName (2) at the end of the MIB: that just ends the walk.
                if (r.errorStatus == 2) break
                if (r.errorStatus != 0) throw IOException("snmp_error_${r.errorStatus}")
                val vb = r.varbinds.firstOrNull() ?: break
                if (vb.value is SnmpValue.EndOfMibView || !Snmp.isUnder(vb.oid, base) || Snmp.compare(vb.oid, cur) <= 0) break
                found += vb; cur = vb.oid
                rows = found.toList()
            }
            finished = true
        }
    }

    companion object { const val MAX = 500 }
}
