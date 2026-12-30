package com.nawody.vpn.data

import android.net.Uri

enum class TlsMode { NONE, SNI }
enum class InjectMode { NORMAL, FRONT, BACK, SPLIT, DOUBLE_SPLIT }

/**
 * Paramètres résolus d'un tunnel. Rien de secret ici n'est journalisé.
 * `proxyHost` non nul = mode Proxy (le payload est alors obligatoire).
 */
data class TunnelSpec(
    val serverHost: String,
    val serverPort: Int,
    val sshUser: String?,
    val sshPassword: String?,
    val tls: TlsMode = TlsMode.NONE,
    val sniHost: String? = null,
    val inject: InjectMode = InjectMode.NORMAL,
    val payload: String? = null,
    val proxyHost: String? = null,
    val proxyPort: Int? = null,
    val dnsServer: String? = null,
    val dnsPublicKey: String? = null
) {
    /** Hôte réellement joint sur le réseau : le proxy s'il existe. */
    val dialHost: String get() = proxyHost ?: serverHost
    val dialPort: Int get() = proxyPort ?: serverPort

    /** Hôte écrit dans le payload ([host]) et dans le SNI. */
    val frontHost: String get() = sniHost ?: serverHost

    fun validate(): TunnelSpec {
        require(serverHost.isNotBlank()) { "Serveur manquant" }
        require(serverPort in 1..65535) { "Port serveur invalide : $serverPort" }
        if (proxyHost != null) require(proxyPort in 1..65535) { "Port proxy invalide : $proxyPort" }
        if (tls == TlsMode.SNI) require(!sniHost.isNullOrBlank()) { "SNI requis pour ce mode" }
        if (inject != InjectMode.NORMAL) require(!payload.isNullOrBlank()) { "Payload requis pour ce mode" }
        return this
    }

    fun encode(): String = Uri.Builder()
        .scheme("nawodyspec")
        .appendQueryParameter("h", serverHost)
        .appendQueryParameter("p", serverPort.toString())
        .appendQueryParameter("u", sshUser.orEmpty())
        .appendQueryParameter("w", sshPassword.orEmpty())
        .appendQueryParameter("t", tls.name)
        .appendQueryParameter("s", sniHost.orEmpty())
        .appendQueryParameter("i", inject.name)
        .appendQueryParameter("y", payload.orEmpty())
        .appendQueryParameter("x", proxyHost.orEmpty())
        .appendQueryParameter("q", proxyPort?.toString().orEmpty())
        .build()
        .toString()

    companion object {
        fun decode(encoded: String): TunnelSpec? = runCatching {
            val u = Uri.parse(encoded)
            TunnelSpec(
                serverHost = u.getQueryParameter("h").orEmpty(),
                serverPort = u.getQueryParameter("p")?.toIntOrNull() ?: 0,
                sshUser = u.getQueryParameter("u")?.takeIf { it.isNotEmpty() },
                sshPassword = u.getQueryParameter("w")?.takeIf { it.isNotEmpty() },
                tls = TlsMode.valueOf(u.getQueryParameter("t") ?: "NONE"),
                sniHost = u.getQueryParameter("s")?.takeIf { it.isNotEmpty() },
                inject = InjectMode.valueOf(u.getQueryParameter("i") ?: "NORMAL"),
                payload = u.getQueryParameter("y")?.takeIf { it.isNotEmpty() },
                proxyHost = u.getQueryParameter("x")?.takeIf { it.isNotEmpty() },
                proxyPort = u.getQueryParameter("q")?.toIntOrNull()
            ).validate()
        }.getOrNull()
    }
}
