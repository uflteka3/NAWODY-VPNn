package com.nawody.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigParserTest {
    @Test fun detectsVless() { assertEquals("VLESS / Xray", ConfigParser.parse("vless://id@example.org:443", "test")?.protocol) }
    @Test fun detectsWireGuard() { assertEquals("WireGuard", ConfigParser.parse("[Interface]\nPrivateKey = test", "test")?.protocol) }
    @Test fun emptyInputIsRejected() { assertNull(ConfigParser.parse("  ", "test")) }
    @Test fun unknownInputIsNotMisclassified() { assertEquals("Format non reconnu", ConfigParser.parse("not-a-profile", "test")?.protocol) }
}
