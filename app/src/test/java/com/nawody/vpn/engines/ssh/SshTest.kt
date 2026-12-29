package com.nawody.vpn.engines.ssh

import com.nawody.vpn.data.SshSettings
import com.nawody.vpn.engines.xray.XrayConfigFactory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class SshTest {
    @Test fun profileSurvivesRoundTrip() {
        val settings = SshSettings(
            "ssh.example.com", 443, "amadou", "p@ss:w+rd #1", tls = true, sni = "www.example.com",
            proxyHost = "proxy.example.com", proxyPort = 8080, payload = "GET / HTTP/1.1[crlf][crlf]"
        )
        assertEquals(settings, SshSettings.parse(settings.toUri("Mon serveur")))
    }

    @Test fun expandsPayloadTags() {
        assertEquals(
            listOf("CONNECT a.com:22\r\n", "Host: a.com\r\n\r\n"),
            Payload.parts("CONNECT [host_port][crlf][split]Host: [host][crlf][crlf]", "a.com", 22)
        )
    }

    @Test fun payloadUpgradeReachesSshBanner() {
        ServerSocket(0).use { server ->
            val fake = thread {
                server.accept().use { client ->
                    val reader = client.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    client.getOutputStream().write(
                        "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n\r\nSSH-2.0-test\r\n".toByteArray()
                    )
                }
            }
            val settings = SshSettings(
                "127.0.0.1", server.localPort, "u", "p",
                payload = "GET / HTTP/1.1[crlf]Host: [host][crlf][crlf]"
            )
            val transport = TunnelTransport(settings) {}
            transport.connect(null, settings.host, settings.port, 5_000)
            assertEquals("SSH-2.0-test", transport.getInputStream()!!.bufferedReader().readLine())
            transport.close()
            fake.join()
        }
    }

    @Test fun sshConfigSendsDnsThroughTcp() {
        val config = JSONObject(
            XrayConfigFactory.build("""{"outbounds":[{"protocol":"socks","tag":"proxy"}]}""", 7, tcpOnly = true)
        )
        assertEquals("tcp://1.1.1.1", config.getJSONObject("dns").getJSONArray("servers").getString(0))
        assertEquals("proxy", config.getJSONArray("outbounds").getJSONObject(0).getString("tag"))
        assertEquals("tun-in", config.getJSONArray("inbounds").getJSONObject(0).getString("tag"))
    }
}
