package com.nawody.vpn.engines.xray

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DnsFallbackTest {
    @Test fun readsTheAddressFromAReply() {
        val query = DnsFallback.query(7, "a.com")
        query[2] = 0x81.toByte()
        query[3] = 0x80.toByte()
        query[7] = 1
        val answer = byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 1, 2, 3, 4)
        assertEquals("1.2.3.4", DnsFallback.parse(7, query + answer))
    }

    @Test fun pinningKeepsTheNameForTlsAndHost() {
        val pinned = JSONObject(
            DnsFallback.pin(
                """{"outbounds":[{"settings":{"vnext":[{"address":"a.com","port":443}]},
                "streamSettings":{"network":"ws","security":"tls"}}]}""",
                "a.com", "1.2.3.4"
            )
        ).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("1.2.3.4", pinned.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0).getString("address"))
        val stream = pinned.getJSONObject("streamSettings")
        assertEquals("a.com", stream.getJSONObject("tlsSettings").getString("serverName"))
        assertEquals("a.com", stream.getJSONObject("wsSettings").getString("host"))
    }
}
