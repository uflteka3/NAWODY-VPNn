package com.nawody.vpn.engines.xray

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class XrayConfigFactoryTest {
    @Test fun buildsRootTunFdAndAndroidOwnedTunInterface() {
        val json = XrayConfigFactory.build(
            """{"outbounds":[{"protocol":"vless","tag":"proxy"}]}""",
            42
        )
        val config = JSONObject(json)
        assertEquals("42", config.getJSONObject("env").getString("xray.tun.fd"))
        assertEquals("vless", config.getJSONArray("outbounds").getJSONObject(0).getString("protocol"))
        val inbound = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("tun", inbound.getString("protocol"))
        val settings = inbound.getJSONObject("settings")
        assertEquals("xray0", settings.getString("name"))
        assertEquals(1500, settings.getInt("mtu"))
        assertFalse(settings.has("autoOutboundsInterface"))
    }

    @Test fun rejectsEmptyOutbounds() {
        assertThrows(IllegalArgumentException::class.java) {
            XrayConfigFactory.build("""{"outbounds":[]}""", 3)
        }
    }

    @Test fun rejectsNegativeTunDescriptor() {
        assertThrows(IllegalArgumentException::class.java) {
            XrayConfigFactory.build("""{"outbounds":[{"protocol":"freedom"}]}""", -1)
        }
    }
}
