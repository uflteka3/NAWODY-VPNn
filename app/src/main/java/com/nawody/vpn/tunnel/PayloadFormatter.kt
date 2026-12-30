package com.nawody.vpn.tunnel

import com.nawody.vpn.data.InjectMode
import com.nawody.vpn.data.TunnelSpec
import java.util.Base64

/**
 * Rend un payload en morceaux prêts à écrire.
 * Le découpage sur [split] se fait AVANT l'expansion des macros.
 */
object PayloadFormatter {

    private const val SPLIT = "[split]"
    private const val CRLF = "\r\n"

    private val UA = "Mozilla/5.0 (Linux; Android 14; SM-A546B) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun render(spec: TunnelSpec, mode: InjectMode, protocol: String = "HTTP/1.1"): List<ByteArray> {
        val template = spec.payload.orEmpty()
        if (template.isBlank()) return emptyList()
        val ctx = Context(spec, protocol)

        val marked = template.split(SPLIT).map { expand(it, ctx) }.filter { it.isNotEmpty() }

        val chunks = when (mode) {
            InjectMode.NORMAL, InjectMode.FRONT, InjectMode.BACK -> listOf(expand(template, ctx))
            InjectMode.SPLIT -> if (marked.size >= 2) marked else halve(expand(template, ctx))
            InjectMode.DOUBLE_SPLIT -> {
                val base = if (marked.size >= 2) marked else halve(expand(template, ctx))
                base.flatMapIndexed { i, part -> if (i == 0) halve(part) else listOf(part) }
            }
        }
        return chunks.filter { it.isNotEmpty() }.map { it.toByteArray(Charsets.ISO_8859_1) }
    }

    private fun halve(text: String): List<String> {
        if (text.length < 4) return listOf(text)
        val cut = text.length / 2
        return listOf(text.substring(0, cut), text.substring(cut))
    }

    private class Context(val spec: TunnelSpec, val protocol: String) {
        val host = spec.serverHost
        val port = spec.serverPort
        val sni = spec.frontHost
        val proxy = spec.proxyHost.orEmpty()
        val proxyPort = spec.proxyPort?.toString().orEmpty()
        val proxyAuth: String = if (spec.proxyUser != null) {
            val raw = "${spec.proxyUser}:${spec.proxyPassword.orEmpty()}"
            "Proxy-Authorization: Basic " + Base64.getEncoder().encodeToString(raw.toByteArray())
        } else ""
    }

    private fun expand(template: String, ctx: Context): String = template
        .replace("[host_port]", "${ctx.host}:${ctx.port}")
        .replace("[proxy_port]", ctx.proxyPort)
        .replace("[proxy_auth]", ctx.proxyAuth)
        .replace("[proxy]", ctx.proxy)
        .replace("[sni]", ctx.sni)
        .replace("[host]", ctx.host)
        .replace("[port]", ctx.port.toString())
        .replace("[protocol]", ctx.protocol)
        .replace("[ua]", UA)
        .replace("[crlf]", CRLF)
        .replace("[cr]", "\r")
        .replace("[lf]", "\n")
        .replace("[random]", randomWord())
        .replace("[timestamp]", (System.currentTimeMillis() / 1000).toString())
        .replace(SPLIT, "")

    private fun randomWord(): String =
        (1..8).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")

    /** Payload CONNECT correct : cible = serveur SSH, Host = bug host. */
    fun defaultPayload(spec: TunnelSpec): String = buildString {
        append("CONNECT [host]:[port] [protocol]").append(CRLF)
        append("Host: [sni]").append(CRLF)
        append("User-Agent: [ua]").append(CRLF)
        if (spec.proxyUser != null) append("[proxy_auth]").append(CRLF)
        append("Proxy-Connection: keep-alive").append(CRLF)
        append("Connection: keep-alive").append(CRLF)
        append(CRLF)
    }
}
