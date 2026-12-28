package com.nawody.vpn.engines.ssh

import java.io.DataInputStream
import java.io.OutputStream

/**
 * Protocole de badvpn-udpgw : longueur (2 octets, petit-boutiste), puis
 * drapeaux, numéro de connexion (petit-boutiste), adresse IP, port et données.
 */
object Udpgw {
    private const val KEEPALIVE = 1
    private const val REBIND = 2
    private const val IPV6 = 8

    class Packet(val id: Int, val ip: ByteArray, val port: Int, val data: ByteArray)

    fun encode(packet: Packet, rebind: Boolean): ByteArray {
        val flags = (if (rebind) REBIND else 0) or (if (packet.ip.size == 16) IPV6 else 0)
        val length = 3 + packet.ip.size + 2 + packet.data.size
        require(length <= 0xffff) { "Paquet UDP trop grand" }
        val head = byteArrayOf(
            length.toByte(), (length shr 8).toByte(), flags.toByte(),
            packet.id.toByte(), (packet.id shr 8).toByte()
        )
        return head + packet.ip + byteArrayOf((packet.port shr 8).toByte(), packet.port.toByte()) + packet.data
    }

    fun write(output: OutputStream, packet: Packet, rebind: Boolean) {
        output.write(encode(packet, rebind))
        output.flush()
    }

    /** Lit la trame suivante ; null pour un simple maintien de connexion. */
    fun read(input: DataInputStream): Packet? {
        val length = input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
        val frame = ByteArray(length).also(input::readFully)
        if (length < 3) return null
        val flags = frame[0].toInt()
        if (flags and KEEPALIVE != 0) return null
        val id = (frame[1].toInt() and 0xff) or ((frame[2].toInt() and 0xff) shl 8)
        val size = if (flags and IPV6 != 0) 16 else 4
        if (length < 3 + size + 2) return null
        val port = ((frame[3 + size].toInt() and 0xff) shl 8) or (frame[4 + size].toInt() and 0xff)
        return Packet(id, frame.copyOfRange(3, 3 + size), port, frame.copyOfRange(5 + size, length))
    }
}
