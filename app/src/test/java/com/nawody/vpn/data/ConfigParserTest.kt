package com.nawody.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigParserTest {
    @Test fun detectsVless() { assertEquals("VLESS / Xray", ConfigParser.parse("vless://id@example.org:443", "test")?.protocol) }
    @Test fun detectsWireGuard() { assertEquals("WireGuard", ConfigParser.parse("[Interface]\nPrivateKey = test", "test")?.protocol) }
    @Test fun detectsHttpProxyUri() { assertEquals("HTTP", ConfigParser.parse("http://proxy.example:8080", "test")?.protocol) }
    @Test fun detectsTlsStunnelConfig() {
        val raw = "[client]\nclient = yes\naccept = 127.0.0.1:8080\nconnect = vpn.example:443\nsni = vpn.example\nverifyChain = yes"
        assertEquals("TLS/SSL (stunnel)", ConfigParser.parse(raw, "test")?.protocol)
    }
    @Test fun detectsSshUri() { assertEquals("SSH", ConfigParser.parse("ssh://user@example.com:22", "test")?.protocol) }
    @Test fun manualXraySelectionKeepsSpecificProtocol() {
        assertEquals("VLESS / Xray", ConfigParser.parse("vless://id@example.org:443", "manual", "V2Ray / Xray")?.protocol)
    }
    @Test fun emptyInputIsRejected() { assertNull(ConfigParser.parse("  ", "test")) }
    @Test fun unknownInputIsNotMisclassified() { assertEquals("Format non reconnu", ConfigParser.parse("not-a-profile", "test")?.protocol) }
    @Test fun decodesNameFromFragment() {
        assertEquals("Mon serveur", ConfigParser.parse("vless://id@example.org:443#Mon%20serveur", "test")?.name)
    }
    @Test fun readsVmessName() {
        val payload = java.util.Base64.getEncoder().encodeToString("{\"ps\":\"Paris\"}".toByteArray())
        assertEquals("Paris", ConfigParser.parse("vmess://$payload", "test")?.name)
    }
    @Test fun splitsSeveralLinks() {
        assertEquals(2, ConfigParser.parseAll("vless://a@example.org:443\ntrojan://b@example.org:443", "test").size)
    }
    @Test fun reimportsExportedBundle() {
        val bundle = "# NAWODY | A | VLESS / Xray\nvless://a@example.org:443\n\n# NAWODY | B | SSH\nssh://u@example.org:22"
        val profiles = ConfigParser.parseAll(bundle, "test")
        assertEquals(listOf("A", "B"), profiles.map { it.name })
        assertEquals(listOf("VLESS / Xray", "SSH"), profiles.map { it.protocol })
    }
}
