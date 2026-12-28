package com.nawody.vpn.engines.xray

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

class VmessLinkTest {
    private fun legacy(json: String) = "vmess://" + Base64.getEncoder().encodeToString(json.toByteArray())

    @Test fun convertsWebSocketTls() {
        val link = legacy("""{"v":"2","ps":"Mon tunnel","add":"vm.example","port":"443","id":"abc","aid":"0","net":"ws","host":"cdn.example","path":"/ws","tls":"tls"}""")
        assertEquals(
            "vmess://abc@vm.example:443?encryption=auto&type=ws&host=cdn.example&path=%2Fws&security=tls&sni=cdn.example#Mon%20tunnel",
            VmessLink.normalize(link)
        )
    }

    @Test fun convertsPlainTcpWithNumericPort() {
        val link = legacy("""{"add":"1.2.3.4","port":80,"id":"abc","net":"tcp","type":"none"}""")
        assertEquals("vmess://abc@1.2.3.4:80?encryption=auto&type=tcp#", VmessLink.normalize(link))
    }

    @Test fun leavesUrlFormUntouched() {
        val link = "vmess://abc@vm.example:443?type=ws"
        assertEquals(link, VmessLink.normalize(link))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncompleteLink() {
        VmessLink.normalize(legacy("""{"add":"vm.example"}"""))
    }
}
