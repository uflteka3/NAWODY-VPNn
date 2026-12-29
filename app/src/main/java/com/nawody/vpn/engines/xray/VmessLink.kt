package com.nawody.vpn.engines.xray

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/**
 * Le format VMess le plus répandu (v2rayN : « vmess:// » suivi d'un JSON en base64)
 * est refusé par libXray, qui n'accepte que la forme « vmess://id@serveur:port?... ».
 * Cette conversion passe de l'une à l'autre et laisse tout autre lien intact.
 */
object VmessLink {
    fun normalize(link: String): String {
        val text = link.trim()
        if (!text.startsWith("vmess://", ignoreCase = true)) return text
        val json = runCatching {
            val payload = text.substring(8).substringBefore("#")
                .filterNot { it.isWhitespace() }
                .replace('-', '+').replace('_', '/')
            JSONObject(String(Base64.getMimeDecoder().decode(payload), Charsets.UTF_8))
        }.getOrNull() ?: return text

        fun field(name: String) = json.optString(name).trim()

        val address = field("add")
        val id = field("id")
        val port = field("port").toIntOrNull()
        require(address.isNotEmpty() && id.isNotEmpty() && port != null) {
            "Lien VMess incomplet : adresse, port ou identifiant manquant."
        }

        val network = field("net").lowercase().ifEmpty { "tcp" }
        val host = field("host")
        val path = field("path")
        val type = field("type")
        val query = linkedMapOf("encryption" to field("scy").ifEmpty { "auto" }, "type" to network)

        when (network) {
            "grpc" -> {
                query["serviceName"] = path
                query["authority"] = host
                if (type == "multi") query["mode"] = "multi"
            }
            "tcp", "raw" -> if (type == "http") {
                query["headerType"] = "http"
                query["host"] = host
                query["path"] = path
            }
            else -> {
                query["host"] = host
                query["path"] = path
            }
        }

        if (field("tls").equals("tls", ignoreCase = true)) {
            query["security"] = "tls"
            query["sni"] = field("sni").ifEmpty { host.substringBefore(",") }.ifEmpty { address }
            query["alpn"] = field("alpn")
            query["fp"] = field("fp")
        }

        val server = if (':' in address && !address.startsWith("[")) "[$address]" else address
        val parameters = query.filterValues { it.isNotEmpty() }
            .entries.joinToString("&") { "${it.key}=${encode(it.value)}" }
        return "vmess://${encode(id)}@$server:$port?$parameters#${encode(field("ps"))}"
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
