package com.nawody.vpn.engines.xray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerCheckTest {
    @Test fun readsFlatAndNestedServer() {
        assertEquals("a.example" to 8443, ServerCheck.target("""{"outbounds":[{"settings":{"address":"a.example","port":8443}}]}"""))
        assertEquals("b.example" to 443, ServerCheck.target("""{"outbounds":[{"settings":{"vnext":[{"address":"b.example","port":443}]}}]}"""))
    }

    @Test fun skipsUdpTransport() {
        assertNull(ServerCheck.target("""{"outbounds":[{"streamSettings":{"network":"kcp"},"settings":{"address":"a","port":1}}]}"""))
    }
}
