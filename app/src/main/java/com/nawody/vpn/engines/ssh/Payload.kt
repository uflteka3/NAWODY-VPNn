package com.nawody.vpn.engines.ssh

/** Remplace les balises d'un payload, comme dans les clients de tunneling courants. */
object Payload {
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android) NawodyVPN"

    /** Chaque élément de la liste est envoyé séparément (balise [split]). */
    fun parts(template: String, host: String, port: Int): List<String> =
        template
            .replace("[host_port]", "$host:$port")
            .replace("[host]", host)
            .replace("[port]", port.toString())
            .replace("[protocol]", "HTTP/1.1")
            .replace("[ua]", USER_AGENT)
            .replace("[crlf]", "\r\n")
            .replace("[cr]", "\r")
            .replace("[lf]", "\n")
            .split("[split]")
            .filter { it.isNotEmpty() }
}
