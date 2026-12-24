package de.jamdevlab.noduslux.net

import de.jamdevlab.noduslux.core.CertMath
import de.jamdevlab.noduslux.core.HttpRequest
import de.jamdevlab.noduslux.core.HttpResult
import de.jamdevlab.noduslux.core.TlsInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Tools for experts; every call is one user action and ends by itself within seconds. */
object ProProbes {

    /** True when a ping with [size] payload bytes and "do not fragment" got an answer. */
    suspend fun pingDontFragment(host: String, size: Int): Boolean = withContext(Dispatchers.IO) {
        val process = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "1", "-M", "do", "-s", size.toString(), host)
            .redirectErrorStream(true).start()
        try {
            process.inputStream.readBytes().let { process.waitFor() == 0 }
        } finally {
            process.destroy()
        }
    }

    /** Handshake with the system trust store; throws with the reason when the certificate is not accepted. */
    suspend fun tls(host: String, port: Int): TlsInfo = withContext(Dispatchers.IO) {
        Socket().use { raw ->
            raw.connect(InetSocketAddress(host, port), 10_000)
            raw.soTimeout = 10_000
            // Wrapping the connected socket sends the host name as SNI.
            (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true).use { socket ->
                socket as SSLSocket
                socket.startHandshake()
                val session = socket.session
                // A plain SSLSocket does not check the host name; HttpsURLConnection does it with this verifier.
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)) {
                    throw SSLPeerUnverifiedException("The certificate does not match $host")
                }
                val chain = session.peerCertificates
                val leaf = chain[0] as X509Certificate
                TlsInfo(
                    protocol = session.protocol,
                    cipher = session.cipherSuite,
                    subject = leaf.subjectX500Principal.getName(javax.security.auth.x500.X500Principal.RFC2253).let(CertMath::display),
                    issuer = leaf.issuerX500Principal.getName(javax.security.auth.x500.X500Principal.RFC2253).let(CertMath::display),
                    notBefore = leaf.notBefore.time,
                    notAfter = leaf.notAfter.time,
                    // Type 2 = dNSName.
                    names = leaf.subjectAlternativeNames.orEmpty().filter { it[0] == 2 }.map { it[1].toString() },
                    chainLength = chain.size,
                )
            }
        }
    }

    private const val BODY_LIMIT = 512 * 1024

    /** One request; time to first byte is the time until the status line arrived (it includes sending the body). */
    suspend fun http(r: HttpRequest, follow: Boolean, timeoutMs: Int): HttpResult = withContext(Dispatchers.IO) {
        val connection = URL(r.url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = follow
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = r.method
            try { r.headers.forEach { (k, v) -> connection.addRequestProperty(k, v) } }
            catch (e: IllegalArgumentException) { throw IOException(e.message, e) } // e.g. a space in the name
            val t0 = System.nanoTime()
            r.body?.let { body ->
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val ttfb = (System.nanoTime() - t0) / 1_000_000
            val headers = connection.headerFields.filterKeys { it != null }.flatMap { (k, values) -> values.map { k to it } }
            val bytes = if (r.method == "HEAD") null
            else (if (code >= 400) connection.errorStream else connection.inputStream)?.use { readUpTo(it, BODY_LIMIT + 1) }
            val total = (System.nanoTime() - t0) / 1_000_000
            HttpResult(
                code, connection.responseMessage.orEmpty(), ttfb, headers,
                bytes?.let { String(it, 0, minOf(it.size, BODY_LIMIT), Charsets.UTF_8) },
                sizeBytes = bytes?.let { minOf(it.size, BODY_LIMIT) } ?: 0, totalMs = total, truncated = (bytes?.size ?: 0) > BODY_LIMIT,
            )
        } finally {
            connection.disconnect()
        }
    }

    internal fun readUpTo(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < limit) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, minOf(n, limit - out.size()))
        }
        return out.toByteArray()
    }

    /** Connects (5 s), sends [payload] and reads up to 4 KB until the peer closes or 3 s pass without data. */
    suspend fun tcpExchange(host: String, port: Int, payload: ByteArray): ByteArray = withContext(Dispatchers.IO) {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 5_000)
            socket.soTimeout = 3_000
            if (payload.isNotEmpty()) socket.getOutputStream().apply { write(payload); flush() }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            try {
                val input = socket.getInputStream()
                while (out.size() < 4096) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, minOf(n, 4096 - out.size()))
                }
            } catch (_: SocketTimeoutException) {
                // Idle for 3 s: the answer is complete as far as we know.
            }
            out.toByteArray()
        }
    }

    /** Sends one datagram and waits 3 s for one reply; empty when none came. */
    suspend fun udpExchange(host: String, port: Int, payload: ByteArray): ByteArray = withContext(Dispatchers.IO) {
        DatagramSocket().use { socket ->
            socket.soTimeout = 3_000
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(host), port))
            val reply = DatagramPacket(ByteArray(4096), 4096)
            try {
                socket.receive(reply)
                reply.data.copyOf(reply.length)
            } catch (_: SocketTimeoutException) {
                ByteArray(0)
            }
        }
    }
}
