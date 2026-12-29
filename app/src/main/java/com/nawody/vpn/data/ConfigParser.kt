package com.nawody.vpn.data

import java.net.URLDecoder
import java.util.Base64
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
        val fallbackName = "Profil $protocol"
        return Profile(
            UUID.randomUUID().toString(),
            profileName(raw) ?: fallbackName,
            protocol,
            raw,
            source
        )
    }

    /**
     * Comme [parse], mais sépare un lot : un lien par ligne, ou un fichier
     * produit par « Exporter tout ».
     */
    fun parseAll(input: String, source: String): List<Profile> {
        val text = input.trim()
        if (text.startsWith(BUNDLE_HEADER)) {
            return text.split(Regex("(?m)^(?=# NAWODY \\| )")).mapNotNull { block ->
                val header = block.substringBefore("\n").removePrefix(BUNDLE_HEADER).trim()
                val profile = parse(block.substringAfter("\n", ""), source) ?: return@mapNotNull null
                val name = header.substringBeforeLast(" | ", "")
                val protocol = header.substringAfterLast(" | ")
                profile.copy(
                    name = name.ifBlank { profile.name },
                    protocol = protocol.ifBlank { profile.protocol }
                )
            }
        }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val onlyLinks = lines.size > 1 && lines.all { line ->
            SHARE_SCHEMES.any { line.startsWith(it, ignoreCase = true) }
        }
        return if (onlyLinks) lines.mapNotNull { parse(it, source) } else listOfNotNull(parse(text, source))
    }

    /** Nom lisible tiré du lien : « #nom » encodé, ou champ « ps » d'un lien VMess. */
    private fun profileName(raw: String): String? {
        if (!SHARE_SCHEMES.any { raw.startsWith(it, ignoreCase = true) }) return null
        val name = if (raw.startsWith("vmess://", ignoreCase = true)) {
            runCatching {
                val json = String(Base64.getMimeDecoder().decode(raw.substring(8).substringBefore("#")), Charsets.UTF_8)
                Regex("\"ps\"\\s*:\\s*\"([^\"\\\\]*)\"").find(json)?.groupValues?.get(1)
            }.getOrNull()
        } else {
            val fragment = raw.substringAfter("#", "").substringBefore("\n")
            runCatching { URLDecoder.decode(fragment.replace("+", "%2B"), "UTF-8") }.getOrDefault(fragment)
        }
        return name?.trim()?.takeIf { it.isNotEmpty() }
    }

    private const val BUNDLE_HEADER = "# NAWODY | "
    private val SHARE_SCHEMES = listOf("vless://", "vmess://", "trojan://", "ss://", "ssh://")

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
