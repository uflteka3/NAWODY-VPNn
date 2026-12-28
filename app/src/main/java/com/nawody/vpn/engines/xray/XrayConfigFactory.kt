package com.nawody.vpn.engines.xray

import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the Xray config for the Android VpnService-owned TUN descriptor.
 * Android owns interface creation; Xray must not enumerate system interfaces.
 */
object XrayConfigFactory {
    const val DEFAULT_MTU = 1500
    const val TUN_INTERFACE_NAME = "xray0"
    private const val TUN_TAG = "tun-in"

    fun build(
        outboundProjection: String,
        tunFd: Int,
        logPath: String? = null,
        probe: ProbeInbound? = null,
        tcpOnly: Boolean = false,
        allowUdp: Boolean = false
    ): String {
        require(tunFd >= 0) { "Descripteur TUN invalide" }

        val projected = JSONObject(outboundProjection)
        val outbounds = projected.optJSONArray("outbounds")
            ?: throw IllegalArgumentException("La conversion Xray ne contient aucun outbound")
        require(outbounds.length() > 0) { "Aucun outbound Xray exploitable" }

        val settings = JSONObject()
            .put("name", TUN_INTERFACE_NAME)
            .put("mtu", DEFAULT_MTU)

        val inbounds = JSONArray().put(
            JSONObject()
                .put("port", 0)
                .put("protocol", "tun")
                .put("settings", settings)
                .put("tag", TUN_TAG)
        )
        // Petit proxy local, protégé par un mot de passe aléatoire : sert au test de connexion.
        if (probe != null) inbounds.put(
            JSONObject()
                .put("listen", "127.0.0.1")
                .put("port", probe.port)
                .put("protocol", "http")
                .put("settings", JSONObject().put(
                    "accounts",
                    JSONArray().put(JSONObject().put("user", probe.user).put("pass", probe.password))
                ))
        )

        val config = JSONObject()
            .put("inbounds", inbounds)
            .put("outbounds", outbounds)
            .put("env", JSONObject().put("xray.tun.fd", tunFd.toString()))

        if (tcpOnly) routeDnsOverTcp(config, outbounds, allowUdp)

        if (logPath != null) config.put(
            "log",
            JSONObject().put("loglevel", "info").put("access", "none").put("error", logPath)
        )

        return config.toString()
    }

    /**
     * Un tunnel SSH ne transporte que du TCP : les requêtes DNS du téléphone sont
     * refaites en TCP à travers le tunnel. Le reste de l'UDP est bloqué sans udpgw.
     */
    private fun routeDnsOverTcp(config: JSONObject, outbounds: JSONArray, allowUdp: Boolean) {
        outbounds.put(JSONObject().put("protocol", "dns").put("tag", "dns-out"))
        outbounds.put(JSONObject().put("protocol", "blackhole").put("tag", "block"))
        config.put(
            "dns",
            JSONObject()
                .put("tag", "dns-query")
                .put("queryStrategy", "UseIPv4")
                .put("servers", JSONArray().put("tcp://1.1.1.1"))
        )
        fun rule(inbound: String, target: String) = JSONObject()
            .put("type", "field")
            .put("inboundTag", JSONArray().put(inbound))
            .put("outboundTag", target)
        val rules = JSONArray().put(rule(TUN_TAG, "dns-out").put("port", "53"))
        if (!allowUdp) rules.put(rule(TUN_TAG, "block").put("network", "udp"))
        rules.put(rule("dns-query", "proxy"))
        config.put("routing", JSONObject().put("rules", rules))
    }
}
