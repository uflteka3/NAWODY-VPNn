package com.nawody.vpn.tunnel

import com.nawody.vpn.data.InjectMode
import com.nawody.vpn.data.TlsMode
import com.nawody.vpn.data.TunnelSpec
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Ouvre le point d'entrée puis applique : [front] -> TLS/SNI -> [back].
 * Le socket retourné est le tuyau brut où passera le handshake SSH.
 */
object TransportStack {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val ACK_TIMEOUT_MS = 8_000
    private const val CHUNK_DELAY_MS = 120L
    private const val MAX_HEADER_BYTES = 8 * 1024

    fun open(spec: TunnelSpec, protect: (Socket) -> Boolean): Socket {
        val raw = Socket()
        raw.tcpNoDelay = true
        raw.soTimeout = CONNECT_TIMEOUT_MS
        check(protect(raw)) { "Socket non protégé par le VPN" }
        raw.connect(InetSocketAddress(spec.dialHost, spec.dialPort), CONNECT_TIMEOUT_MS)

        var socket: Socket = raw
        try {
            if (spec.inject == InjectMode.FRONT) writeChunks(raw, spec)

            if (spec.tls == TlsMode.SNI) socket = tlsWrap(socket, spec.frontHost)

            if (spec.inject == InjectMode.BACK || spec.inject == InjectMode.SPLIT) {
                writeChunks(socket, spec)
            }
            if (spec.needsHttpAck) awaitSuccess(socket)

            socket.soTimeout = 0
            return socket
        } catch (error: Throwable) {
            runCatching { socket.close() }
            runCatching { raw.close() }
            throw error
        }
    }

    private fun writeChunks(socket: Socket, spec: TunnelSpec) {
        val mode = if (spec.inject == InjectMode.FRONT || spec.inject == InjectMode.BACK) {
            InjectMode.NORMAL
        } else spec.inject
        val chunks = PayloadFormatter.render(spec, mode)
        val out = socket.getOutputStream()
        chunks.forEachIndexed { index, chunk ->
            out.write(chunk)
            out.flush()
            if (index < chunks.lastIndex) Thread.sleep(CHUNK_DELAY_MS)
        }
    }

    private fun tlsWrap(socket: Socket, sni: String): SSLSocket {
        val ssl = factory.createSocket(socket, sni, socket.port, true) as SSLSocket
        ssl.sslParameters = ssl.sslParameters.apply {
            serverNames = listOf(SNIHostName(sni))
            protocols = arrayOf("TLSv1.2", "TLSv1.3")
            endpointIdentificationAlgorithm = null
        }
        ssl.startHandshake()
        return ssl
    }

    /**
     * Consomme la réponse HTTP d'établissement, corps compris,
     * pour ne pas laisser d'octets devant le banner SSH.
     */
    private fun awaitSuccess(socket: Socket) {
        socket.soTimeout = ACK_TIMEOUT_MS
        val input = socket.getInputStream()
        val head = StringBuilder()
        var b: Int
        while (head.length < MAX_HEADER_BYTES) {
            b = input.read()
            if (b < 0) break
            head.append(b.toChar())
            if (head.endsWith("\r\n\r\n")) break
        }
        if (head.isEmpty()) return

        val lines = head.split("\r\n")
        val code = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull()
        when {
            code == 407 -> throw IllegalStateException("Proxy : authentification refusée (407)")
            code != null && code !in 200..299 && code != 101 ->
                throw IllegalStateException("Injection refusée : ${lines.firstOrNull()}")
        }
        drainBody(input, lines)
    }

    private fun drainBody(input: java.io.InputStream, headers: List<String>) {
        val chunked = headers.any { it.startsWith("Transfer-Encoding:", true) && it.contains("chunked", true) }
        if (chunked) {
            var line: StringBuilder
            while (true) {
                line = StringBuilder()
                var b: Int
                while (true) {
                    b = input.read(); if (b < 0) return
                    if (b == '\r'.code) { input.read(); break }
                    line.append(b.toChar())
                }
                val size = line.toString().trim().toIntOrNull(16) ?: return
                if (size == 0) { input.read(); input.read(); return }
                repeat(size) { if (input.read() < 0) return }
                input.read(); input.read()
            }
        }
        val length = headers.firstOrNull { it.startsWith("Content-Length:", true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: return
        repeat(length) { if (input.read() < 0) return }
    }

    /** Journalise le sujet du certificat : utile pour repérer un MITM. */
    var certObserver: ((String) -> Unit)? = null

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            runCatching { certObserver?.invoke(chain.firstOrNull()?.subjectDN?.name.orEmpty()) }
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val factory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), null) }.socketFactory
    }
}
