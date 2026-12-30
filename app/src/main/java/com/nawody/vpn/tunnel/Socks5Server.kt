package com.nawody.vpn.tunnel

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * SOCKS5 minimal en loopback. Chaque CONNECT devient un canal SSH
 * `direct-tcpip` fourni par l'appelant.
 */
class Socks5Server(private val channelFactory: (String, Int) -> Socket) {

    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    val port: Int get() = server?.localPort ?: -1

    fun start(): Int {
        val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        server = socket
        running.set(true)
        thread(isDaemon = true, name = "nawody-socks5") {
            while (running.get()) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                thread(isDaemon = true) { handle(client) }
            }
        }
        return socket.localPort
    }

    fun stop() {
        running.set(false)
        runCatching { server?.close() }
        server = null
    }

    private fun handle(client: Socket) {
        client.use { c ->
            val input = c.getInputStream()
            val output = c.getOutputStream()
            if (!greet(input, output)) return
            val target = request(input, output) ?: return
            val remote = runCatching { channelFactory(target.first, target.second) }.getOrNull()
            if (remote == null) {
                output.write(byteArrayOf(5, 1, 0, 1, 0, 0, 0, 0, 0, 0))
                return
            }
            remote.use { r ->
                output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
                output.flush()
                val up = thread(isDaemon = true) { pump(input, r.getOutputStream(), c, r) }
                pump(r.getInputStream(), output, c, r)
                up.join(500)
            }
        }
    }

    private fun greet(input: InputStream, output: OutputStream): Boolean {
        val head = ByteArray(2).also { readFully(input, it) }
        if (head[0].toInt() != 5) return false
        readFully(input, ByteArray(head[1].toInt() and 0xFF))
        output.write(byteArrayOf(5, 0))
        output.flush()
        return true
    }

    private fun request(input: InputStream, output: OutputStream): Pair<String, Int>? {
        val head = ByteArray(4).also { readFully(input, it) }
        if (head[0].toInt() != 5 || head[1].toInt() != 1) return null
        val host = when (head[3].toInt() and 0xFF) {
            1 -> ByteArray(4).also { readFully(input, it) }
                .joinToString(".") { (it.toInt() and 0xFF).toString() }
            3 -> ByteArray(input.read()).also { readFully(input, it) }.toString(Charsets.UTF_8)
            4 -> ByteArray(16).also { readFully(input, it) }.let { InetAddress.getByAddress(it).hostAddress }
            else -> return null
        }
        val portBytes = ByteArray(2).also { readFully(input, it) }
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
        return host to port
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
