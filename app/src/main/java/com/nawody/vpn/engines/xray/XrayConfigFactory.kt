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

    fun build(outboundProjection: String, tunFd: Int): String {
        require(tunFd >= 0) { "Descripteur TUN invalide" }

        val projected = JSONObject(outboundProjection)
        val outbounds = projected.optJSONArray("outbounds")
            ?: throw IllegalArgumentException("La conversion Xray ne contient aucun outbound")
        require(outbounds.length() > 0) { "Aucun outbound Xray exploitable" }

        val settings = JSONObject()
            .put("name", TUN_INTERFACE_NAME)
            .put("mtu", DEFAULT_MTU)

        val config = JSONObject()
            .put(
                "inbounds",
                JSONArray().put(
                    JSONObject()
                        .put("port", 0)
                        .put("protocol", "tun")
                        .put("settings", settings)
                )
            )
            .put("outbounds", outbounds)
            .put("env", JSONObject().put("xray.tun.fd", tunFd.toString()))

        return config.toString()
    }
}
