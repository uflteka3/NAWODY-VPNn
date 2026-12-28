package com.nawody.vpn.engines.ssh

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Proxy SOCKS5 local : chaque connexion passe dans un canal SSH (UDP via udpgw).
 * Protégé par un mot de passe aléatoire pour que les autres applications ne l'utilisent pas.
 */
class SocksServer(private val session: Session, private val udpgwPort: Int = 0) : AutoCloseable {
    val user: String = UUID.randomUUID().toString()
    val password: String = UUID.randomUUID().toString()

    private val server = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool()
    val port: Int get() = server.localPort

    fun start() {
        pool.execute {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { pool.execute { serve(client) } }.onFailure { client.close() }
            }
        }
    }

    private fun serve(client: Socket) {
        var channel: ChannelDirectTCPIP? = null
        try {
            client.soTimeout = 15_000
            val input = DataInputStream(client.getInputStream())
            val output = client.getOutputStream()
            if (!authenticate(input, output)) return

            require(input.readUnsignedByte() == 5)
            val command = input.readUnsignedByte()
            input.readUnsignedByte()
            val host = when (input.readUnsignedByte()) {
                1 -> InetAddress.getByAddress(ByteArray(4).also(input::readFully)).hostAddress
                3 -> String(ByteArray(input.readUnsignedByte()).also(input::readFully), Charsets.US_ASCII)
                4 -> InetAddress.getByAddress(ByteArray(16).also(input::readFully)).hostAddress
                else -> return reply(output, 8)
            }
            val targetPort = input.readUnsignedShort()
            if (command == 3 && udpgwPort > 0) return associateUdp(client, input, output)
            if (command != 1 || host == null) return reply(output, 7)

            val direct = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
            channel = direct
            direct.setHost(host)
            direct.setPort(targetPort)
            val remoteInput = direct.inputStream
            val remoteOutput = direct.outputStream
            try {
                direct.connect(10_000)
            } catch (error: Exception) {
                return reply(output, 5)
            }
            reply(output, 0)
            client.soTimeout = 0

            pool.execute {
                runCatching { copy(input, remoteOutput) }
                runCatching { remoteOutput.close() }
            }
            copy(remoteInput, output)
        } catch (ignored: Exception) {
            // Connexion coupée : rien d'autre à faire que la fermer.
        } finally {
            channel?.disconnect()
            runCatching { client.close() }
        }
    }

    private fun associateUdp(client: Socket, input: InputStream, output: OutputStream) {
        UdpRelay(session, udpgwPort, pool).use { relay ->
            try {
                relay.start()
            } catch (error: Exception) {
                return reply(output, 5)
            }
            output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, (relay.port shr 8).toByte(), relay.port.toByte()))
            output.flush()
            // L'association dure tant que la connexion de contrôle reste ouverte.
            client.soTimeout = 0
            while (input.read() >= 0) Unit
        }
    }

    private fun authenticate(input: DataInputStream, output: OutputStream): Boolean {
        if (input.readUnsignedByte() != 5) return false
        input.readFully(ByteArray(input.readUnsignedByte()))
        output.write(byteArrayOf(5, 2))
        input.readUnsignedByte()
        val name = String(ByteArray(input.readUnsignedByte()).also(input::readFully), Charsets.US_ASCII)
        val pass = String(ByteArray(input.readUnsignedByte()).also(input::readFully), Charsets.US_ASCII)
        val valid = name == user && pass == password
        output.write(byteArrayOf(1, if (valid) 0 else 1))
        return valid
    }

    private fun reply(output: OutputStream, code: Int) {
        output.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        output.flush()
    }

    private fun copy(from: InputStream, to: OutputStream) {
        val buffer = ByteArray(16_384)
        while (true) {
            val count = from.read(buffer)
            if (count < 0) return
            to.write(buffer, 0, count)
            to.flush()
        }
    }

    override fun close() {
        runCatching { server.close() }
        pool.shutdownNow()
    }
}
