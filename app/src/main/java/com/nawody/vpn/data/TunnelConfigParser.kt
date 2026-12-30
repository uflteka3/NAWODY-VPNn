package com.nawody.vpn.data

import java.util.UUID

/** Détection + extraction. Aucune connexion n'est tentée ici. */
object TunnelConfigParser {

    val selectableProtocols = listOf("SSH", "V2Ray / Xray", "TLS/SSL (stunnel)", "HTTP")

    suspend fun parse(input: String, source: String): Profile? {
        val raw = input.trim()
        if (raw.isEmpty()) return null

        if (raw.startsWith("darktunnel://") || DarkTunnelDecoder.sniff(raw)) {
            val decoded = runCatching { DarkTunnelDecoder.decode(raw) }.getOrNull()
            val spec = decoded?.let { DarkTunnelDecoder.toSpec(it) }
            return Profile(
                UUID.randomUUID().toString(), nameOf(decoded), "SSH", raw, source, spec?.validate()
            )
        }

        if (raw.startsWith("ssh://")) {
            val spec = parseSshUri(raw)
            return Profile(UUID.randomUUID().toString(), "Profil SSH", "SSH", raw, source, spec?.validate())
        }

        val arrow = parseArrowFormat(raw)
        if (arrow != null) {
            return Profile(UUID.randomUUID().toString(), "Profil SSH", "SSH", raw, source, arrow.validate())
        }

        val protocol = detect(raw)
        return Profile(UUID.randomUUID().toString(), "Profil $protocol", protocol, raw, source)
    }

    fun parseEhi(bytes: ByteArray, source: String): Profile? {
        val decoded = runCatching { EhiDecoder.decode(bytes) }.getOrNull() ?: return null
        val spec = EhiDecoder.toSpec(decoded) ?: return null
        val name = decoded.optString("configName").ifBlank { "Config .ehi" }
        return Profile(UUID.randomUUID().toString(), name, "SSH", decoded.toString(), source, spec.validate())
    }

    /** `ssh://user:pass@host:port` */
    private fun parseSshUri(raw: String): TunnelSpec? = runCatching {
        val withoutScheme = raw.removePrefix("ssh://")
        val userInfo = withoutScheme.substringBefore("@").takeIf { withoutScheme.contains("@") }
        val hostPart = withoutScheme.substringAfter("@")
        val host = hostPart.substringBefore(":").substringBefore("/")
        val port = hostPart.substringAfter(":", "22").substringBefore("/").toIntOrNull() ?: 22
        TunnelSpec(
            serverHost = host,
            serverPort = port,
            sshUser = userInfo?.substringBefore(":"),
            sshPassword = userInfo?.substringAfter(":", "")?.takeIf { it.isNotEmpty() }
        )
    }.getOrNull()

    /** Format DarkTunnel : `serveur:port@utilisateur:motdepasse`. */
    private fun parseArrowFormat(raw: String): TunnelSpec? {
        val line = raw.lineSequence().firstOrNull { it.contains("@") && it.contains(":") } ?: return null
        val left = line.substringBefore("@")
        val right = line.substringAfter("@")
        if (!left.contains(":") || !right.contains(":")) return null
        val host = left.substringBefore(":")
        val port = left.substringAfter(":").substringBefore(":").toIntOrNull() ?: return null
        if (host.isBlank() || port !in 1..65535) return null
        return TunnelSpec(
            serverHost = host,
            serverPort = port,
            sshUser = right.substringBefore(":"),
            sshPassword = right.substringAfter(":")
        )
    }

    private fun nameOf(decoded: org.json.JSONObject?): String =
        decoded?.optString("configName")?.takeIf { it.isNotBlank() } ?: "Config DarkTunnel"

    private fun detect(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.startsWith("vless://") -> "VLESS / Xray"
            lower.startsWith("vmess://") -> "VMess / Xray"
            lower.startsWith("trojan://") -> "Trojan / Xray"
            lower.startsWith("ss://") -> "Shadowsocks"
            lower.startsWith("ssh://") -> "SSH"
            lower.startsWith("http://") -> "HTTP"
            lower.startsWith("https://") -> "TLS/SSL"
            lower.contains("[interface]") && lower.contains("privatekey") -> "WireGuard"
            lower.startsWith("openvpn://") || lower.contains("<openvpn") -> "OpenVPN"
            lower.startsWith("{") && lower.contains("\"outbounds\"") -> "Xray JSON"
            lower.contains("client = yes") && lower.contains("accept =") -> "TLS/SSL (stunnel)"
            else -> "Format non reconnu"
        }
    }
}
