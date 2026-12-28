package com.nawody.vpn.engines.ssh

import com.nawody.vpn.data.SshSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class DnsttTest {
    private val settings = SshSettings("a.com", 22, "u", "p", dnsttDomain = "t.a.com", dnsttKey = "ab12")

    @Test fun slowDnsFieldsAreSaved() {
        val full = settings.copy(dnsttResolver = "https://dns.example/dns-query")
        assertEquals(full, SshSettings.parse(full.toUri()))
    }

    @Test fun buildsUdpArguments() {
        assertEquals(
            listOf("-udp", "8.8.8.8:53", "-pubkey", "ab12", "t.a.com", "127.0.0.1:7000"),
            Dnstt.arguments(settings, 7000)
        )
    }
}
