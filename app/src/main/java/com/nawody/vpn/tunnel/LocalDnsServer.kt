package com.nawody.vpn.tunnel

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Relais DNS : reçoit en UDP sur le loopback et interroge l'amont en DNS-over-TCP
 * à travers le canal tunnel (SSH ne transporte pas l'UDP).
 */
class LocalDnsServer(
    private val upstream: String,
    private val dial: (String, Int) -> Socket
) {
    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    val port: Int get() = socket?.localPort ?: -1

    fun start(): Int {
        val udp = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        socket = udp
        running.set(true)
        thread(isDaemon = true, name = "nawody-dns") {
            val buffer = ByteArray(1500)
            while (running.get()) {
                val packet = DatagramPacket(buffer, buffer.size)
                if (runCatching { udp.receive(packet) }.isFailure) continue
                val query = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                val from = packet.socketAddress
                thread(isDaemon = true) {
                    val answer = runCatching { resolve(query) }.getOrNull()
                    if (answer != null) {
                        runCatching { udp.send(DatagramPacket(answer, answer.size, from)) }
                    }
                }
            }
        }
        return udp.localPort
    }

    private fun resolve(query: ByteArray): ByteArray? {
        dial(upstream, 53).use { s ->
            s.soTimeout = 5_000
            val out = s.getOutputStream()
            out.write(byteArrayOf((query.size shr 8).toByte(), query.size.toByte()))
            out.write(query)
            out.flush()
            val input = s.getInputStream()
            val length = ByteArray(2)
            readFully(input, length)
            val size = ((length[0].toInt() and 0xFF) shl 8) or (length[1].toInt() and 0xFF)
            if (size !in 12..4096) return null
            return ByteArray(size).also { readFully(input, it) }
        }
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw IllegalStateException("Flux fermé")
            offset += read
        }
    }

    fun stop() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
    }
}
