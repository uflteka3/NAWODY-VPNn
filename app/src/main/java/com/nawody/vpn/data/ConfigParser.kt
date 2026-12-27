package com.nawody.vpn.data

import java.util.UUID

/** Détection indicative : la validation complète sera faite par le moteur choisi. */
object ConfigParser {
    fun parse(input: String, source: String): Profile? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        val protocol = when {
            raw.startsWith("vless://", true) -> "VLESS / Xray"
            raw.startsWith("vmess://", true) -> "VMess / Xray"
            raw.startsWith("trojan://", true) -> "Trojan / Xray"
            raw.startsWith("ss://", true) -> "Shadowsocks"
            raw.startsWith("ssh://", true) -> "SSH"
            raw.startsWith("wireguard://", true) || raw.contains("[Interface]") -> "WireGuard"
            raw.startsWith("openvpn://", true) || raw.contains("<openvpn", true) || (raw.contains("client") && raw.contains("remote ")) -> "OpenVPN"
            raw.startsWith("{") && raw.contains("\"outbounds\"") -> "Xray JSON"
            else -> "Format non reconnu"
        }
        val fragment = raw.substringAfter("#", "").substringBefore("\n").takeIf { it.isNotBlank() }
        return Profile(UUID.randomUUID().toString(), fragment ?: protocol, protocol, raw, source)
    }
}
