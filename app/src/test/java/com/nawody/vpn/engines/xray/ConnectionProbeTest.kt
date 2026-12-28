package com.nawody.vpn.engines.xray

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionProbeTest {
    private val inbound = ProbeInbound(1234, "u", "p")

    @Test fun sendsAuthenticatedProxyRequest() {
        val request = ConnectionProbe.request(inbound, "example.org", "/generate_204")
        assertTrue(request.startsWith("GET http://example.org/generate_204 HTTP/1.1\r\n"))
        assertTrue("Proxy-Authorization: Basic dTpw\r\n" in request)
    }

    @Test fun acceptsOnly204() {
        assertTrue(ConnectionProbe.isSuccess("HTTP/1.1 204 No Content"))
        assertFalse(ConnectionProbe.isSuccess("HTTP/1.1 503 Service Unavailable"))
        assertFalse(ConnectionProbe.isSuccess("HTTP/1.1 200 OK"))
        assertFalse(ConnectionProbe.isSuccess(null))
    }

    @Test fun addsLocalProbeAndLogToConfig() {
        val config = JSONObject(XrayConfigFactory.build("""{"outbounds":[{"protocol":"vless"}]}""", 5, "/x.log", inbound))
        assertEquals("127.0.0.1", config.getJSONArray("inbounds").getJSONObject(1).getString("listen"))
        assertEquals("/x.log", config.getJSONObject("log").getString("error"))
    }
}
