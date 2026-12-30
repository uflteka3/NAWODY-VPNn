package com.nawody.vpn.data

import android.net.Uri

enum class TlsMode { NONE, SNI }
enum class InjectMode { NORMAL, FRONT, BACK, SPLIT, DOUBLE_SPLIT }

/**
 * Paramètres résolus d'un tunnel.
 * `[host]` = serveur SSH, `[sni]` = bug host, `[proxy]` = proxy.
 */
data class TunnelSpec(
    val serverHost: String,
    val serverPort: Int,
    val sshUser: String? = null,
    val sshPassword: String? = null,
    val sshPrivateKey: String? = null,
    val tls: TlsMode = TlsMode.NONE,
    val sniHost: String? = null,
    val inject: InjectMode = InjectMode.NORMAL,
    val payload: String? = null,
    val expectHttpResponse: Boolean = false,
    val proxyHost: String? = null,
    val proxyPort: Int? = null,
    val proxyUser: String? = null,
    val proxyPassword: String? = null,
    val dnsUpstream: String = "1.1.1.1",
    val dnsPublicKey: String? = null,
    val viaSocksPort: Int? = null,
    val mtu: Int = DEFAULT_MTU
) {
    /** Hôte réellement joint sur le réseau : le proxy s'il existe. */
    val dialHost: String get() = proxyHost ?: serverHost
    val dialPort: Int get() = proxyPort ?: serverPort

    /** Nom porté par le SNI et l'en-tête Host. */
    val frontHost: String get() = sniHost ?: serverHost

    /** Vrai si le payload est censé recevoir une réponse HTTP. */
    val needsHttpAck: Boolean
        get() = expectHttpResponse && inject != InjectMode.NORMAL && !payload.isNullOrBlank()

    fun validate(): TunnelSpec {
        require(serverHost.isNotBlank()) { "Serveur manquant" }
        require(serverPort in 1..65535) { "Port serveur invalide : $serverPort" }
        require(!serverHost.contains(' ')) { "Serveur invalide : $serverHost" }
        if (proxyHost != null) {
            require(!proxyHost.isBlank()) { "Proxy déclaré sans hôte" }
            require((proxyPort ?: 0) in 1..65535) { "Port proxy invalide : $proxyPort" }
        }
        if (tls == TlsMode.SNI) require(!sniHost.isNullOrBlank()) { "SNI requis pour ce mode" }
        if (inject != InjectMode.NORMAL) require(!payload.isNullOrBlank()) { "Payload requis" }
        if (inject != InjectMode.NORMAL && tls == TlsMode.NONE && payload!!.contains("[sni]")) {
            require(!sniHost.isNullOrBlank()) { "Payload utilisant [sni] sans SNI" }
        }
        require(mtu in 1280..1500) { "MTU hors bornes : $mtu" }
        return this
    }

    fun encode(): String = Uri.Builder()
        .scheme("nawodyspec")
        .appendQueryParameter("h", serverHost)
        .appendQueryParameter("p", serverPort.toString())
        .appendQueryParameter("u", sshUser.orEmpty())
        .appendQueryParameter("w", sshPassword.orEmpty())
        .appendQueryParameter("k", sshPrivateKey.orEmpty())
        .appendQueryParameter("t", tls.name)
        .appendQueryParameter("s", sniHost.orEmpty())
        .appendQueryParameter("i", inject.name)
        .appendQueryParameter("y", payload.orEmpty())
        .appendQueryParameter("a", if (expectHttpResponse) "1" else "0")
        .appendQueryParameter("x", proxyHost.orEmpty())
        .appendQueryParameter("q", proxyPort?.toString().orEmpty())
        .appendQueryParameter("xu", proxyUser.orEmpty())
        .appendQueryParameter("xw", proxyPassword.orEmpty())
        .appendQueryParameter("m", mtu.toString())
        .build()
        .toString()

    companion object {
        const val DEFAULT_MTU = 1350

        fun decode(encoded: String): TunnelSpec? = runCatching {
            val u = Uri.parse(encoded)
            TunnelSpec(
                serverHost = u.getQueryParameter("h").orEmpty(),
                serverPort = u.getQueryParameter("p")?.toIntOrNull() ?: 0,
                sshUser = u.getQueryParameter("u")?.takeIf { it.isNotEmpty() },
                sshPassword = u.getQueryParameter("w")?.takeIf { it.isNotEmpty() },
                sshPrivateKey = u.getQueryParameter("k")?.takeIf { it.isNotEmpty() },
                tls = TlsMode.valueOf(u.getQueryParameter("t") ?: "NONE"),
                sniHost = u.getQueryParameter("s")?.takeIf { it.isNotEmpty() },
                inject = InjectMode.valueOf(u.getQueryParameter("i") ?: "NORMAL"),
                payload = u.getQueryParameter("y")?.takeIf { it.isNotEmpty() },
                expectHttpResponse = u.getQueryParameter("a") == "1",
                proxyHost = u.getQueryParameter("x")?.takeIf { it.isNotEmpty() },
                proxyPort = u.getQueryParameter("q")?.toIntOrNull(),
                proxyUser = u.getQueryParameter("xu")?.takeIf { it.isNotEmpty() },
                proxyPassword = u.getQueryParameter("xw")?.takeIf { it.isNotEmpty() },
                mtu = u.getQueryParameter("m")?.toIntOrNull() ?: DEFAULT_MTU
            ).validate()
        }.getOrNull()
    }
}
