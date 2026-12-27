package com.nawody.vpn.engines.xray

import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the Xray config for the Android VpnService-owned TUN descriptor.
 * The outbound list is produced and validated by the pinned libXray converter.
 */
object XrayConfigFactory {
    const val DEFAULT_MTU = 1500

    fun build(outboundProjection: String, tunFd: Int, physicalInterface: String): String {
        require(tunFd >= 0) { "Descripteur TUN invalide" }
        require(physicalInterface.isNotBlank()) { "Interface réseau physique introuvable" }

        val projected = JSONObject(outboundProjection)
        val outbounds = projected.optJSONArray("outbounds")
            ?: throw IllegalArgumentException("La conversion Xray ne contient aucun outbound")
        require(outbounds.length() > 0) { "Aucun outbound Xray exploitable" }

        val config = JSONObject()
            .put(
                "inbounds",
                JSONArray().put(
                    JSONObject()
                        .put("port", 0)
                        .put("protocol", "tun")
                        .put(
                            "settings",
                            JSONObject()
                                .put("mtu", DEFAULT_MTU)
                                .put("autoOutboundsInterface", physicalInterface)
                        )
                )
            )
            .put("outbounds", outbounds)
            .put("env", JSONObject().put("xray.tun.fd", tunFd.toString()))

        return config.toString()
    }
}
