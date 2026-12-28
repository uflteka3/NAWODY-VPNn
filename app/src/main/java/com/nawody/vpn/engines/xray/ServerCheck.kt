package com.nawody.vpn.engines.xray

import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Teste le serveur directement, sans VPN ni Xray, pour savoir où se situe une panne. */
object ServerCheck {
    /** Adresse et port du serveur (TCP), ou null s'il n'y a pas de test TCP possible. */
    fun target(projection: String): Pair<String, Int>? = runCatching {
        val outbound = JSONObject(projection).getJSONArray("outbounds").getJSONObject(0)
        val network = outbound.optJSONObject("streamSettings")?.optString("network")
        if (network == "kcp" || network == "hysteria") return null
        val settings = outbound.getJSONObject("settings")
        val server = settings.optJSONArray("vnext")?.optJSONObject(0)
            ?: settings.optJSONArray("servers")?.optJSONObject(0)
            ?: settings
        val address = server.optString("address")
        val port = server.optInt("port")
        if (address.isEmpty() || port <= 0) null else address to port
    }.getOrNull()

    fun run(address: String, port: Int, report: (String) -> Unit) {
        val ip = try {
            InetAddress.getByName(address)
        } catch (error: Exception) {
            report("Test direct : adresse du serveur introuvable (DNS).")
            return
        }
        report("Test direct : adresse trouvée (${ip.hostAddress}).")
        val started = System.nanoTime()
        try {
            Socket().use { it.connect(InetSocketAddress(ip, port), 8_000) }
            report("Test direct : port $port ouvert (${(System.nanoTime() - started) / 1_000_000} ms).")
        } catch (error: Exception) {
            report("Test direct : port $port injoignable (serveur éteint ou bloqué par le réseau).")
        }
    }
}
