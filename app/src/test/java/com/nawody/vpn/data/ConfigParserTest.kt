package com.nawody.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigParserTest {
    @Test fun detectsVless() { assertEquals("VLESS / Xray", ConfigParser.parse("vless://id@example.org:443", "test")?.protocol) }
    @Test fun detectsWireGuard() { assertEquals("WireGuard", ConfigParser.parse("[Interface]\nPrivateKey = test", "test")?.protocol) }
    @Test fun detectsHttpProxyUri() { assertEquals("HTTP", ConfigParser.parse("http://proxy.example:8080", "test")?.protocol) }
    @Test fun detectsTlsStunnelConfig() {
        val raw = "[client]\\nclient = yes\\naccept = 127.0.0.1:8080\\nconnect = vpn.example:443\\nsni = vpn.example\\nverifyChain = yes"
        assertEquals("TLS/SSL (stunnel)", ConfigParser.parse(raw, "test")?.protocol)
    }
    @Test fun detectsSshUri() { assertEquals("SSH", ConfigParser.parse("ssh://user@example.com:22", "test")?.protocol) }
    @Test fun manualXraySelectionKeepsSpecificProtocol() {
        assertEquals("VLESS / Xray", ConfigParser.parse("vless://id@example.org:443", "manual", "V2Ray / Xray")?.protocol)
    }
    @Test fun emptyInputIsRejected() { assertNull(ConfigParser.parse("  ", "test")) }
    @Test fun unknownInputIsNotMisclassified() { assertEquals("Format non reconnu", ConfigParser.parse("not-a-profile", "test")?.protocol) }
}
