package com.nawody.vpn.engines.xray

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.random.Random

/** Quand le DNS du réseau échoue, demande l'adresse du serveur à un DNS public. */
object DnsFallback {
    private val SERVERS = listOf("1.1.1.1", "8.8.8.8")

    fun resolve(name: String): String? {
        for (server in SERVERS) {
            val address = runCatching {
                DatagramSocket().use { socket ->
                    socket.soTimeout = 4_000
                    val id = Random.nextInt(0x10000)
                    val query = query(id, name)
                    socket.send(DatagramPacket(query, query.size, InetSocketAddress(server, 53)))
                    val buffer = ByteArray(1_500)
                    val response = DatagramPacket(buffer, buffer.size)
                    socket.receive(response)
                    parse(id, buffer.copyOf(response.length))
                }
            }.getOrNull()
            if (address != null) return address
        }
        return null
    }

    fun query(id: Int, name: String): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf((id shr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        name.trimEnd('.').split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.size in 1..63) { "Nom de serveur invalide" }
            write(bytes.size)
            write(bytes)
        }
        write(byteArrayOf(0, 0, 1, 0, 1))
    }.toByteArray()

    /** Première adresse IPv4 de la réponse, ou null. */
    fun parse(id: Int, data: ByteArray): String? {
        fun byte(index: Int) = data[index].toInt() and 0xff
        fun short(index: Int) = (byte(index) shl 8) or byte(index + 1)
        fun skipName(start: Int): Int {
            var index = start
            while (true) {
                val length = byte(index)
                if (length == 0) return index + 1
                if (length >= 0xc0) return index + 2
                index += length + 1
            }
        }
        return runCatching {
            if (short(0) != id || byte(3) and 0x0f != 0) return null
            var index = 12
            repeat(short(4)) { index = skipName(index) + 4 }
            repeat(short(6)) {
                index = skipName(index)
                val type = short(index)
                val length = short(index + 8)
                index += 10
                if (type == 1 && length == 4) {
                    return InetAddress.getByAddress(data.copyOfRange(index, index + 4)).hostAddress
                }
                index += length
            }
            null
        }.getOrNull()
    }

    /** Remplace le nom par l'adresse IP, en gardant le nom pour TLS (SNI) et l'en-tête Host. */
    fun pin(projection: String, name: String, ip: String): String {
        val root = JSONObject(projection)
        val outbound = root.getJSONArray("outbounds").getJSONObject(0)
        val settings = outbound.getJSONObject("settings")
        val server = settings.optJSONArray("vnext")?.optJSONObject(0)
            ?: settings.optJSONArray("servers")?.optJSONObject(0)
            ?: settings
        server.put("address", ip)
        val stream = outbound.optJSONObject("streamSettings") ?: return root.toString()

        fun keep(section: String, key: String) {
            val target = stream.optJSONObject(section) ?: JSONObject().also { stream.put(section, it) }
            if (target.optString(key).isEmpty()) target.put(key, name)
        }
        if (stream.optString("security") == "tls") keep("tlsSettings", "serverName")
        when (stream.optString("network")) {
            "ws", "websocket" -> keep("wsSettings", "host")
            "httpupgrade" -> keep("httpupgradeSettings", "host")
            "xhttp", "splithttp" -> keep("xhttpSettings", "host")
            "grpc" -> keep("grpcSettings", "authority")
        }
        return root.toString()
    }
}
