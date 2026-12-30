package com.nawody.vpn.engines.xray

import org.json.JSONObject

/** Réécrit un JSON Xray issu d'un lien partagé pour imposer le bug host. */
object V2raySniRewriter {

    fun apply(config: String, sniHost: String, fingerprint: String = "chrome"): String {
        val root = JSONObject(config)
        val outbounds = root.optJSONArray("outbounds") ?: return config
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            outbound.optJSONObject("streamSettings")?.let { stream ->
                stream.put("security", "tls")
                stream.put("tlsSettings", JSONObject()
                    .put("serverName", sniHost)
                    .put("allowInsecure", true)
                    .put("fingerprint", fingerprint))
                stream.optJSONObject("wsSettings")?.put("host", sniHost)
                stream.optJSONObject("grpcSettings")?.put("authority", sniHost)
                stream.optJSONObject("httpupgradeSettings")?.put("host", sniHost)
            }
        }
        return root.toString()
    }
}
