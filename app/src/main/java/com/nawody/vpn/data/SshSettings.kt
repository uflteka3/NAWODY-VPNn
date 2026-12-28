package com.nawody.vpn.data

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Profil SSH, enregistré sous la forme
 * ssh://utilisateur:motdepasse@serveur:port?tls=1&sni=…&proxy=hôte:port&payload=…#nom
 */
data class SshSettings(
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val tls: Boolean = false,
    val sni: String = "",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val payload: String = "",
    /** Port du service udpgw sur le serveur ; 0 = pas d'UDP. */
    val udpgwPort: Int = 0,
    /** SlowDNS : actif quand le domaine est rempli. */
    val dnsttDomain: String = "",
    val dnsttKey: String = "",
    val dnsttResolver: String = ""
) {
    /** Machine à laquelle le téléphone se connecte réellement. */
    val entryHost: String get() = proxyHost.ifBlank { host }
    val entryPort: Int get() = if (proxyHost.isBlank()) port else proxyPort

    fun toUri(name: String = ""): String {
        val query = buildList {
            if (tls) add("tls=1")
            if (sni.isNotBlank()) add("sni=${encode(sni)}")
            if (proxyHost.isNotBlank()) add("proxy=${encode("$proxyHost:$proxyPort")}")
            if (payload.isNotBlank()) add("payload=${encode(payload)}")
            if (udpgwPort > 0) add("udpgw=$udpgwPort")
            if (dnsttDomain.isNotBlank()) {
                add("dnstt=${encode(dnsttDomain)}")
                add("pubkey=${encode(dnsttKey)}")
                if (dnsttResolver.isNotBlank()) add("resolver=${encode(dnsttResolver)}")
            }
        }.joinToString("&")
        val address = if (':' in host) "[$host]" else host
        return buildString {
            append("ssh://${encode(user)}:${encode(password)}@$address:$port")
            if (query.isNotEmpty()) append("?$query")
            if (name.isNotBlank()) append("#${encode(name)}")
        }
    }

    companion object {
        fun parse(raw: String): SshSettings {
            val text = raw.trim()
            require(text.startsWith("ssh://", ignoreCase = true)) {
                "Profil SSH non reconnu : recrée-le avec « Créer un profil SSH »."
            }
            val body = text.substring(6).substringBefore("#")
            val authority = body.substringBefore("?")
            val query = body.substringAfter("?", "").split("&")
                .filter { '=' in it }
                .associate { it.substringBefore("=") to decode(it.substringAfter("=")) }

            require('@' in authority) { "Utilisateur SSH manquant." }
            val credentials = authority.substringBeforeLast("@")
            val (host, port) = splitAddress(authority.substringAfterLast("@"), 22)
            val (proxyHost, proxyPort) = query["proxy"]?.takeIf { it.isNotBlank() }
                ?.let { splitAddress(it, 80) } ?: ("" to 0)
            val user = decode(credentials.substringBefore(":"))

            require(user.isNotBlank()) { "Utilisateur SSH manquant." }
            require(host.isNotBlank()) { "Adresse du serveur SSH manquante." }
            return SshSettings(
                host = host,
                port = port,
                user = user,
                password = decode(credentials.substringAfter(":", "")),
                tls = query["tls"] == "1",
                sni = query["sni"].orEmpty(),
                proxyHost = proxyHost,
                proxyPort = proxyPort,
                payload = query["payload"].orEmpty(),
                udpgwPort = query["udpgw"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 0,
                dnsttDomain = query["dnstt"].orEmpty(),
                dnsttKey = query["pubkey"].orEmpty(),
                dnsttResolver = query["resolver"].orEmpty()
            )
        }

        fun splitAddress(value: String, defaultPort: Int): Pair<String, Int> {
            val text = value.trim().removeSuffix("/")
            val host: String
            val portText: String
            if (text.startsWith("[")) {
                host = text.substring(1).substringBefore("]")
                portText = text.substringAfter("]", "").removePrefix(":")
            } else if (text.count { it == ':' } == 1) {
                host = text.substringBefore(":")
                portText = text.substringAfter(":")
            } else {
                host = text
                portText = ""
            }
            val port = if (portText.isEmpty()) defaultPort else portText.toIntOrNull()
            require(port != null && port in 1..65535) { "Port invalide." }
            return host to port
        }

        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        private fun decode(value: String) =
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
    }
}
