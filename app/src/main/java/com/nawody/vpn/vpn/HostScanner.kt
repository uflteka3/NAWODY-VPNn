package com.nawody.vpn.hosts

import com.nawody.vpn.data.TlsMode
import com.nawody.vpn.data.InjectMode
import com.nawody.vpn.data.TunnelSpec
import com.nawody.vpn.tunnel.PayloadFormatter
import com.nawody.vpn.tunnel.TransportStack
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HostProbe(val host: String, val ok: Boolean, val latencyMs: Long, val reason: String? = null)

/**
 * Sonde un bug host : TLS + SNI + payload CONNECT vers le serveur de test.
 * Le socket est protégé (hors TUN) pour mesurer sur le réseau réel.
 */
object HostScanner {

    suspend fun probe(
        host: String,
        testServer: String,
        testPort: Int,
        payloadTemplate: String,
        protect: (java.net.Socket) -> Boolean
    ): HostProbe = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val spec = TunnelSpec(
            serverHost = testServer,
            serverPort = testPort,
            tls = TlsMode.SNI,
            sniHost = host,
            inject = InjectMode.BACK,
            payload = payloadTemplate,
            expectHttpResponse = true
        )
        runCatching { TransportStack.open(spec, protect).use { } }
            .fold(
                onSuccess = { HostProbe(host, true, System.currentTimeMillis() - start) },
                onFailure = { HostProbe(host, false, System.currentTimeMillis() - start, it.message) }
            )
    }

    suspend fun scan(
        hosts: List<String>,
        testServer: String,
        testPort: Int,
        payloadTemplate: String,
        protect: (java.net.Socket) -> Boolean,
        parallelism: Int = 6
    ): List<HostProbe> = coroutineScope {
        hosts.chunked(parallelism).flatMap { batch ->
            batch.map { host -> async { probe(host, testServer, testPort, payloadTemplate, protect) } }
                .awaitAll()
        }.sortedByDescending { it.ok }.sortedBy { it.latencyMs }
    }
}
