package com.nawody.vpn.engines.ssh

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketAddress
import java.util.concurrent.ExecutorService

/** Une association UDP SOCKS5, transportée vers le service udpgw du serveur SSH. */
class UdpRelay(
    private val session: Session,
    private val udpgwPort: Int,
    private val pool: ExecutorService
) : AutoCloseable {
    private val socket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
    private var channel: ChannelDirectTCPIP? = null
    @Volatile private var client: SocketAddress? = null
    val port: Int get() = socket.localPort

    // Numéro de connexion par destination ; les plus anciennes sont réutilisées.
    private val ids = LinkedHashMap<String, Int>(16, 0.75f, true)

    fun start() {
        val direct = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
        channel = direct
        direct.setHost("127.0.0.1")
        direct.setPort(udpgwPort)
        val input = DataInputStream(direct.inputStream)
        val output = direct.outputStream
        direct.connect(10_000)

        pool.execute {
            runCatching {
                val buffer = ByteArray(65_535)
                while (true) {
                    val datagram = DatagramPacket(buffer, buffer.size)
                    socket.receive(datagram)
                    client = datagram.socketAddress
                    val length = datagram.length
                    // En-tête SOCKS : réservé(2), fragment, type d'adresse, adresse, port.
                    if (length < 10 || buffer[2].toInt() != 0) continue
                    val size = when (buffer[3].toInt()) { 1 -> 4; 4 -> 16; else -> continue }
                    val start = 4 + size + 2
                    if (length < start) continue
                    val ip = buffer.copyOfRange(4, 4 + size)
                    val targetPort = ((buffer[4 + size].toInt() and 0xff) shl 8) or (buffer[5 + size].toInt() and 0xff)
                    val (id, rebind) = idFor("${InetAddress.getByAddress(ip).hostAddress}:$targetPort")
                    Udpgw.write(output, Udpgw.Packet(id, ip, targetPort, buffer.copyOfRange(start, length)), rebind)
                }
            }
        }
        pool.execute {
            runCatching {
                while (true) {
                    val packet = Udpgw.read(input) ?: continue
                    val target = client ?: continue
                    val header = byteArrayOf(0, 0, 0, if (packet.ip.size == 4) 1 else 4) + packet.ip +
                        byteArrayOf((packet.port shr 8).toByte(), packet.port.toByte())
                    val reply = header + packet.data
                    socket.send(DatagramPacket(reply, reply.size, target))
                }
            }
        }
    }

    @Synchronized
    private fun idFor(destination: String): Pair<Int, Boolean> {
        ids[destination]?.let { return it to false }
        if (ids.size < MAX_CONNECTIONS) {
            val id = ids.size
            ids[destination] = id
            return id to true
        }
        val oldest = ids.entries.iterator().next()
        val id = oldest.value
        ids.remove(oldest.key)
        ids[destination] = id
        return id to true
    }

    override fun close() {
        socket.close()
        channel?.disconnect()
    }

    private companion object {
        const val MAX_CONNECTIONS = 200
    }
}
