package com.nawody.vpn.tunnel

import com.nawody.vpn.data.InjectMode
import com.nawody.vpn.data.TlsMode
import com.nawody.vpn.data.TunnelSpec
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Ouvre un socket vers le point d'entrée puis applique la chaîne
 * TLS/SNI -> injection de payload. Le résultat est le tuyau brut
 * dans lequel le handshake SSH passera.
 */
object TransportStack {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val HANDSHAKE_TIMEOUT_MS = 15_000

    fun open(spec: TunnelSpec, protect: (Socket) -> Boolean): Socket {
        val raw = Socket()
        raw.tcpNoDelay = true
        raw.soTimeout = CONNECT_TIMEOUT_MS
        protect(raw)
        raw.connect(InetSocketAddress(spec.dialHost, spec.dialPort), CONNECT_TIMEOUT_MS)

        var socket: Socket = raw
        try {
            if (spec.tls == TlsMode.SNI) {
                socket = tlsWrap(socket, spec.frontHost)
            }
            if (spec.inject != InjectMode.NORMAL && !spec.payload.isNullOrBlank()) {
                inject(socket, spec)
            }
            socket.soTimeout = 0
            return socket
        } catch (error: Throwable) {
            runCatching { socket.close() }
            runCatching { raw.close() }
            throw error
        }
    }

    private fun tlsWrap(socket: Socket, sni: String): SSLSocket {
        val ssl = trustAllFactory().createSocket(
            socket, sni, socket.port, true
        ) as SSLSocket
        ssl.sslParameters = ssl.sslParameters.apply {
            serverNames = listOf(javax.net.ssl.SNIHostName(sni))
            endpointIdentificationAlgorithm = null
        }
        ssl.startHandshake()
        return ssl
    }

    private fun inject(socket: Socket, spec: TunnelSpec) {
        val chunks = PayloadFormatter.render(
            spec.payload.orEmpty(), spec.frontHost, spec.dialPort, spec.inject
        )
        val out = socket.getOutputStream()
        chunks.forEachIndexed { index, chunk ->
            out.write(chunk)
            out.flush()
            if (index < chunks.lastIndex) Thread.sleep(120)
        }
        awaitSuccess(socket)
    }

    /** Consomme la réponse HTTP jusqu'à un 2xx/101, ou échoue. */
    private fun awaitSuccess(socket: Socket) {
        socket.soTimeout = HANDSHAKE_TIMEOUT_MS
        val input = socket.getInputStream()
        val head = StringBuilder()
        val buffer = ByteArray(1)
        while (head.length < 512) {
            val read = input.read(buffer)
            if (read < 0) break
            head.append((buffer[0].toInt() and 0xFF).toChar())
            if (head.endsWith("\r\n\r\n")) break
        }
        socket.soTimeout = CONNECT_TIMEOUT_MS
        val line = head.lineSequence().firstOrNull().orEmpty()
        val code = line.split(' ').getOrNull(1)?.toIntOrNull()
        when {
            code == null -> Unit // pas de réponse HTTP : on laisse SSH tenter
            code in 200..299 || code == 101 -> Unit
            code == 407 -> throw IllegalStateException("Proxy : authentification requise (407)")
            else -> throw IllegalStateException("Injection refusée par le réseau : $line")
        }
    }

    private val trustAll: X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun trustAllFactory(): SSLSocketFactory =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), null) }.socketFactory

    fun shutdownTimeoutSeconds() = TimeUnit.MILLISECONDS.toSeconds(CONNECT_TIMEOUT_MS)
}
