package com.nawody.vpn.engines.xray

import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.UUID

data class ProbeInbound(val port: Int, val user: String, val password: String) {
    companion object {
        fun random() = ProbeInbound(
            port = ServerSocket(0).use { it.localPort },
            user = "nawody",
            password = UUID.randomUUID().toString()
        )
    }
}

/** Vérifie qu'une page répond réellement à travers le serveur, via le proxy local de Xray. */
object ConnectionProbe {
    private val TARGETS = listOf(
        "www.gstatic.com" to "/generate_204",
        "cp.cloudflare.com" to "/generate_204"
    )

    /** Durée en millisecondes, ou null si aucune cible ne répond. */
    fun run(inbound: ProbeInbound, timeoutMs: Int = 10_000): Long? {
        for ((host, path) in TARGETS) {
            val started = System.nanoTime()
            val ok = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", inbound.port), timeoutMs)
                    socket.soTimeout = timeoutMs
                    socket.getOutputStream().apply {
                        write(request(inbound, host, path).toByteArray(Charsets.US_ASCII))
                        flush()
                    }
                    isSuccess(socket.getInputStream().bufferedReader().readLine())
                }
            }.getOrDefault(false)
            if (ok) return (System.nanoTime() - started) / 1_000_000
        }
        return null
    }

    fun request(inbound: ProbeInbound, host: String, path: String): String {
        val credentials = Base64.getEncoder()
            .encodeToString("${inbound.user}:${inbound.password}".toByteArray(Charsets.US_ASCII))
        return "GET http://$host$path HTTP/1.1\r\n" +
            "Host: $host\r\n" +
            "Proxy-Authorization: Basic $credentials\r\n" +
            "Connection: close\r\n\r\n"
    }

    /** Seul 204 prouve que la vraie cible a répondu (pas une page d'opérateur ou une erreur). */
    fun isSuccess(statusLine: String?): Boolean =
        statusLine?.split(" ")?.getOrNull(1) == "204"
}
