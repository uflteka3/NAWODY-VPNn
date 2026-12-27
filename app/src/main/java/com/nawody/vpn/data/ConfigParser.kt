package com.nawody.vpn.data

import java.util.UUID

/**
 * Détection de format uniquement. La reconnaissance ne signifie pas que le moteur
 * correspondant est déjà intégré ni que la configuration est valide.
 */
object ConfigParser {
    val selectableProtocols = listOf(
        "V2Ray / Xray",
        "SSH",
        "TLS/SSL (stunnel)",
        "TLS/SSL",
        "HTTP"
    )

    fun parse(input: String, source: String, selectedProtocol: String? = null): Profile? {
        val raw = input.trim()
        if (raw.isEmpty()) return null

        val protocol = selectedProtocol?.let { normalizeSelectedProtocol(it, raw) } ?: detect(raw)
        val fragment = raw.substringAfter("#", "").substringBefore("\n")
            .takeIf { it.isNotBlank() && "://" in raw }
        val fallbackName = when (protocol) {
            "VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON" -> "Profil $protocol"
            else -> "Profil $protocol"
        }
        return Profile(
            UUID.randomUUID().toString(),
            fragment ?: fallbackName,
            protocol,
            raw,
            source
        )
    }

    private fun normalizeSelectedProtocol(value: String, raw: String): String = when (value) {
        "V2Ray / Xray" -> detect(raw).takeIf { it in setOf("VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON") } ?: "Xray JSON"
        "TLS/SSL (stunnel)" -> "TLS/SSL (stunnel)"
        else -> value
    }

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
            lower.startsWith("openvpn://") || lower.contains("<openvpn", true) ||
                (lower.contains("client") && lower.contains("remote ")) -> "OpenVPN"
            lower.startsWith("{") && lower.contains("\"outbounds\"") -> "Xray JSON"
            isStunnelConfig(raw) -> "TLS/SSL (stunnel)"
            isSshConfig(raw) -> "SSH"
            isHttpProxyConfig(raw) -> "HTTP"
            else -> "Format non reconnu"
        }
    }

    private fun isStunnelConfig(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.contains("client = yes") &&
            Regex("(?m)^\\s*(accept|connect)\\s*=").containsMatchIn(lower) &&
            (lower.contains("sni =") || lower.contains("verifychain") ||
                lower.contains("cafile") || lower.contains("sslversion"))
    }

    private fun isSshConfig(raw: String): Boolean {
        val lower = raw.lowercase()
        return (lower.contains("host ") && lower.contains("hostname ") &&
            (lower.contains("user ") || lower.contains("port "))) ||
            (lower.contains("host=") && lower.contains("username=") &&
                (lower.contains("password=") || lower.contains("privatekey=")))
    }

    private fun isHttpProxyConfig(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.startsWith("http ") || lower.startsWith("proxy ") ||
            (lower.contains("proxy_host") && lower.contains("proxy_port"))
    }
}
