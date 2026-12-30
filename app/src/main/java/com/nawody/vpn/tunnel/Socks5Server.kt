package com.nawody.vpn.tunnel

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class Socks5Server(private val channelFactory: (String, Int) -> Socket) {

    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    val port: Int get() = server?.localPort ?: -1

    fun start(): Int {
        val socket = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
        server = socket
        running.set(true)
        thread(isDaemon = true, name = "nawody-socks5") {
            while (running.get()) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                thread(isDaemon = true) { runCatching { handle(client) } }
            }
        }
        return socket.localPort
    }

    fun stop() {
        running.set(false)
        runCatching { server?.close() }
        server = null
    }

    private fun handle(client: Socket) = client.use { c ->
        c.tcpNoDelay = true
        val input = c.getInputStream()
        val output = c.getOutputStream()
        if (!greet(input, output)) return
        when (val request = request(input, output)) {
            null -> return
            Request.UdpAssociate -> {
                // SSH ne transporte pas l'UDP : refus explicite et immédiat.
                output.write(byteArrayOf(5, 0x07, 0, 1, 0, 0, 0, 0, 0, 0))
                output.flush()
            }
            is Request.Connect -> relay(c, input, output, request.host, request.port)
        }
    }

    private fun relay(client: Socket, input: InputStream, output: OutputStream, host: String, port: Int) {
        val remote = runCatching { channelFactory(host, port) }.getOrNull()
        if (remote == null) {
            output.write(byteArrayOf(5, 4, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            return
        }
        remote.use { r ->
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            val up = thread(isDaemon = true) { pump(input, r.getOutputStream(), client, r) }
            pump(r.getInputStream(), output, client, r)
            up.join(1_000)
        }
    }

    private fun greet(input: InputStream, output: OutputStream): Boolean {
        val head = ByteArray(2)
        readFully(input, head)
        if (head[0].toInt() and 0xFF != 5) return false
        readFully(input, ByteArray(head[1].toInt() and 0xFF))
        output.write(byteArrayOf(5, 0))
        output.flush()
        return true
    }

    private sealed interface Request {
        data class Connect(val host: String, val port: Int) : Request
        data object UdpAssociate : Request
    }

    private fun request(input: InputStream, output: OutputStream): Request? {
        val head = ByteArray(4)
        readFully(input, head)
        if (head[0].toInt() and 0xFF != 5) return null
        val command = head[1].toInt() and 0xFF
        val host = when (head[3].toInt() and 0xFF) {
            1 -> ByteArray(4).also { readFully(input, it) }
                .joinToString(".") { (it.toInt() and 0xFF).toString() }
            3 -> {
                val length = ByteArray(1).also { readFully(input, it) }
                ByteArray(length[0].toInt() and 0xFF).also { readFully(input, it) }
                    .toString(Charsets.UTF_8)
            }
            4 -> ByteArray(16).also { readFully(input, it) }
                .let { InetAddress.getByAddress(it).hostAddress }
            else -> return null
        }
        val portBytes = ByteArray(2)
        readFully(input, portBytes)
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
        return when (command) {
            1 -> if (host.isBlank()) null else Request.Connect(host, port)
            3 -> Request.UdpAssociate
            else -> null
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw IllegalStateException("Flux fermé")
            offset += read
        }
    }

    private fun pump(from: InputStream, to: OutputStream, a: Socket, b: Socket) {
        val buffer = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = from.read(buffer)
                if (read < 0) break
                to.write(buffer, 0, read)
                to.flush()
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { a.close() }
            runCatching { b.close() }
        }
    }
}
