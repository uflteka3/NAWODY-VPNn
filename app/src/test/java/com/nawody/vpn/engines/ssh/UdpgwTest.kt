package com.nawody.vpn.engines.ssh

import com.nawody.vpn.data.LockedConfig
import com.nawody.vpn.data.SshSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.DataInputStream

class UdpgwTest {
    @Test fun frameRoundTrip() {
        val sent = Udpgw.Packet(300, byteArrayOf(8, 8, 8, 8), 443, byteArrayOf(1, 2, 3))
        val bytes = Udpgw.encode(sent, rebind = true)
        assertArrayEquals(byteArrayOf(12, 0, 2, 44, 1, 8, 8, 8, 8, 1, -69, 1, 2, 3), bytes)
        val read = Udpgw.read(DataInputStream(bytes.inputStream()))!!
        assertEquals(300, read.id)
        assertEquals(443, read.port)
        assertArrayEquals(sent.data, read.data)
    }

    @Test fun udpgwPortIsSaved() {
        val settings = SshSettings("a.com", 22, "u", "p", udpgwPort = 7300)
        assertEquals(settings, SshSettings.parse(settings.toUri()))
    }

    @Test fun lockedFileNeedsTheRightPassword() {
        val locked = LockedConfig.lock("ssh://u:p@a.com:22", "secret123")
        assertEquals("ssh://u:p@a.com:22", LockedConfig.unlock(locked, "secret123"))
        assertThrows(Exception::class.java) { LockedConfig.unlock(locked, "mauvais") }
    }
}
