package com.nawody.vpn.engines.xray

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class XrayConfigFactoryTest {
    @Test fun buildsRootTunFdAndPhysicalInterface() {
        val json = XrayConfigFactory.build(
            """{"outbounds":[{"protocol":"vless","tag":"proxy"}]}""",
            42,
            "wlan0"
        )
        val config = JSONObject(json)
        assertEquals("42", config.getJSONObject("env").getString("xray.tun.fd"))
        assertEquals("vless", config.getJSONArray("outbounds").getJSONObject(0).getString("protocol"))
        val inbound = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("tun", inbound.getString("protocol"))
        assertEquals("wlan0", inbound.getJSONObject("settings").getString("autoOutboundsInterface"))
        assertEquals(1500, inbound.getJSONObject("settings").getInt("mtu"))
    }

    @Test fun rejectsEmptyOutbounds() {
        assertThrows(IllegalArgumentException::class.java) {
            XrayConfigFactory.build("""{"outbounds":[]}""", 3, "wlan0")
        }
    }

    @Test fun rejectsMissingPhysicalInterface() {
        assertThrows(IllegalArgumentException::class.java) {
            XrayConfigFactory.build("""{"outbounds":[{"protocol":"freedom"}]}""", 3, " ")
        }
    }
}
