package com.nawody.vpn.engines.ssh

import com.jcraft.jsch.Proxy
import com.jcraft.jsch.SocketFactory
import com.nawody.vpn.data.SshSettings
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Chemin jusqu'au serveur SSH : TCP, puis TLS (SNI) et payload si demandés. */
class TunnelTransport(
    private val settings: SshSettings,
    private val report: (String) -> Unit
) : Proxy {
    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun connect(socketFactory: SocketFactory?, host: String, port: Int, timeout: Int) {
        val wait = if (timeout > 0) timeout else 20_000
        var current = Socket()
        socket = current
        current.connect(InetSocketAddress(settings.entryHost, settings.entryPort), wait)
        current.soTimeout = wait
        current.tcpNoDelay = true
        report("Connexion TCP à ${settings.entryHost}:${settings.entryPort} établie.")

        if (settings.tls) {
            current = startTls(current)
            socket = current
        }

        val stream = PushbackInputStream(current.getInputStream(), 8)
        input = stream
        output = current.getOutputStream()
        if (settings.payload.isNotBlank()) sendPayload(stream, current.getOutputStream())
    }

    /**
     * Le certificat extérieur n'est pas vérifié, car le SNI peut différer du serveur.
     * L'identité du serveur est contrôlée par sa clé SSH (voir [KnownHosts]).
     */
    private fun startTls(plain: Socket): Socket {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        val name = settings.sni.ifBlank { settings.host }
        val tls = context.socketFactory.createSocket(plain, name, settings.entryPort, true) as SSLSocket
        val isIpAddress = ':' in name || name.all { it.isDigit() || it == '.' }
        if (!isIpAddress) tls.sslParameters = tls.sslParameters.apply { serverNames = listOf(SNIHostName(name)) }
        tls.startHandshake()
        report("TLS établi (${tls.session.protocol}, SNI : $name).")
        return tls
    }

    private fun sendPayload(stream: PushbackInputStream, out: OutputStream) {
        val parts = Payload.parts(settings.payload, settings.host, settings.port)
        parts.forEachIndexed { index, part ->
            out.write(part.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            if (index < parts.lastIndex) Thread.sleep(150)
        }
        report("Payload envoyé.")

        var lastStatus = ""
        repeat(MAX_RESPONSES) {
            val start = ByteArray(4)
            var read = 0
            while (read < start.size) {
                val count = stream.read(start, read, start.size - read)
                if (count < 0) throw IOException("Le serveur a fermé la connexion après le payload. $lastStatus")
                read += count
            }
            stream.unread(start)
            val prefix = String(start, Charsets.ISO_8859_1)
            if (prefix != "HTTP") return
            lastStatus = readLine(stream)
            var headerCount = 0
            while (readLine(stream).isNotEmpty()) {
                if (++headerCount > 100) throw IOException("Réponse HTTP trop longue.")
            }
            report("Réponse : $lastStatus")
            val code = lastStatus.split(" ").getOrNull(1)
            if (code == "101" || code == "200") return
        }
        throw IOException("Payload refusé : $lastStatus")
    }

    private fun readLine(stream: InputStream): String {
        val line = StringBuilder()
        while (true) {
            val byte = stream.read()
            if (byte < 0) throw IOException("Connexion fermée pendant la réponse HTTP.")
            if (byte == '\n'.code) return line.toString().trimEnd('\r')
            line.append(byte.toChar())
            if (line.length > 8_192) throw IOException("Réponse HTTP trop longue.")
        }
    }

    override fun getInputStream(): InputStream? = input
    override fun getOutputStream(): OutputStream? = output
    override fun getSocket(): Socket? = socket

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private companion object {
        const val MAX_RESPONSES = 3
    }
}
