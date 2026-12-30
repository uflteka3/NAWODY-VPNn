package com.nawody.vpn.tunnel

import com.nawody.vpn.data.InjectMode
import java.util.Locale

/**
 * Rend un payload HTTP utilisable : macros puis découpage selon le mode.
 * `[host]` et `[port]` désignent le bug host (SNI), jamais le serveur SSH.
 */
object PayloadFormatter {

    private val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun render(
        template: String,
        host: String,
        port: Int,
        mode: InjectMode,
        protocol: String = "HTTP/1.1"
    ): List<ByteArray> {
        val expanded = expand(template, host, port, protocol)
        val crlf = "\r\n"
        return when (mode) {
            InjectMode.NORMAL -> listOf(bytes(expanded))
            InjectMode.FRONT -> {
                val cut = expanded.length / 2
                listOf(bytes(expanded.substring(0, cut)), bytes(expanded.substring(cut)))
            }
            InjectMode.BACK -> listOf(bytes(expanded), bytes("$crlf$crlf"))
            InjectMode.SPLIT -> splitOnce(expanded)
            InjectMode.DOUBLE_SPLIT -> {
                val parts = splitOnce(expanded)
                parts.flatMapIndexed { index, part ->
                    if (index == 0) splitOnce(String(part)) else listOf(part)
                }
            }
        }
    }

    private fun splitOnce(text: String): List<ByteArray> {
        val marker = "[split]"
        if (!text.contains(marker)) {
            val cut = text.length / 2
            return listOf(bytes(text.substring(0, cut)), bytes(text.substring(cut)))
        }
        return text.split(marker).map { bytes(it) }
    }

    private fun expand(template: String, host: String, port: Int, protocol: String): String =
        template
            .replace("[host_port]", "$host:$port")
            .replace("[host]", host)
            .replace("[port]", port.toString())
            .replace("[protocol]", protocol)
            .replace("[ua]", UA)
            .replace("[crlf]", "\r\n")
            .replace("[cr]", "\r")
            .replace("[lf]", "\n")
            .replace("[split]", "")
            .replace("[random]", randomWord())
            .replace("[rotate]", randomWord())
            .replace("[timestamp]", (System.currentTimeMillis() / 1000).toString())

    private fun randomWord(): String =
        (1..8).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")

    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    fun defaultPayload(host: String): String =
        """CONNECT $host:443 HTTP/1.1${'\r'}${'\n'}Host: $host${'\r'}${'\n'}"""
            .plus("User-Agent: [ua][crlf]Connection: keep-alive[crlf][crlf]")
            .lowercase(Locale.ROOT)
            .let { it } // conservé tel quel pour lisibilité
}
