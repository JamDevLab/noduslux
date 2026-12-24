package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.Mqtt
import de.jamdevlab.noduslux.core.MqttPacket
import de.jamdevlab.noduslux.core.Snmp
import de.jamdevlab.noduslux.core.SnmpMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** One MQTT connection; [write] may be called from any thread. */
class MqttConnection(private val socket: Socket) {
    private val out = socket.getOutputStream()
    @Synchronized fun write(bytes: ByteArray) { out.write(bytes); out.flush() }
    fun close() = runCatching { socket.close() }
}

/** MQTT and SNMP network access; every call is one user action and ends when its coroutine is cancelled. */
object DevProbes {
    private const val KEEPALIVE_SEC = 30

    /**
     * Connects, subscribes to [filter] and delivers every message to [onMessage] until cancelled or the
     * connection breaks. [onConnected] gets the connection once the broker accepted it.
     */
    suspend fun mqtt(
        host: String, port: Int, tls: Boolean, user: String?, password: String?, filter: String,
        onConnected: (MqttConnection) -> Unit, onMessage: suspend (MqttPacket.Publish) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val raw = Socket()
        var conn: MqttConnection? = null
        try {
            raw.connect(InetSocketAddress(host, port), 10_000)
            val socket: Socket = if (tls) {
                // Wrapping the connected socket sends the host name as SNI; the system trust store decides.
                (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true).also {
                    it as SSLSocket
                    it.soTimeout = 10_000
                    it.startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, it.session)) throw SSLPeerUnverifiedException("The certificate does not match $host")
                }
            } else raw
            conn = MqttConnection(socket)
            val input = socket.getInputStream().buffered()
            val clientId = "noduslux-" + (1..6).joinToString("") { "0123456789abcdef".random().toString() }
            conn.write(Mqtt.connect(clientId, user, password, KEEPALIVE_SEC))
            socket.soTimeout = 10_000
            val ack = Mqtt.read(input)
            if (ack !is MqttPacket.ConnAck) throw IOException("no CONNACK")
            if (ack.returnCode != 0) throw IOException("mqtt_refused_${ack.returnCode}")
            conn.write(Mqtt.subscribe(1, filter))
            onConnected(conn)
            // Short read timeout so cancellation and keepalive are checked every second.
            // shortcut: a timeout in the middle of a packet ends the session, only a timeout before the first byte is retried.
            socket.soTimeout = 1_000
            var lastSend = System.nanoTime()
            val ctx = currentCoroutineContext()
            while (true) {
                ctx.ensureActive()
                if ((System.nanoTime() - lastSend) / 1_000_000_000L >= KEEPALIVE_SEC / 2) { conn.write(Mqtt.PINGREQ); lastSend = System.nanoTime() }
                try {
                    input.mark(1)
                    val first = input.read()
                    if (first < 0) throw IOException("connection closed")
                    input.reset()
                } catch (_: SocketTimeoutException) { continue }
                socket.soTimeout = 10_000
                val p = Mqtt.read(input)
                socket.soTimeout = 1_000
                if (p is MqttPacket.Publish) {
                    if (p.qos == 1 && p.packetId != null) { conn.write(Mqtt.puback(p.packetId)); lastSend = System.nanoTime() }
                    onMessage(p)
                }
            }
        } finally {
            conn?.let { runCatching { it.write(Mqtt.DISCONNECT_PACKET) } }
            conn?.close(); raw.close()
        }
    }

    /** Sends one request and returns the first reply; throws [SocketTimeoutException] after [timeoutMs]. */
    suspend fun snmp(host: String, request: ByteArray, timeoutMs: Int = 3_000): SnmpMessage = withContext(Dispatchers.IO) {
        DatagramSocket().use { s ->
            s.soTimeout = timeoutMs
            val address = InetAddress.getByName(host)
            s.send(DatagramPacket(request, request.size, address, 161))
            val buf = ByteArray(65_535)
            val reply = DatagramPacket(buf, buf.size)
            s.receive(reply)
            Snmp.decode(buf.copyOf(reply.length))
        }
    }
}
