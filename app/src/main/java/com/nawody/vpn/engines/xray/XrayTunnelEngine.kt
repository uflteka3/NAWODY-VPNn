package com.nawody.vpn.engines.xray

import android.content.Context
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.nawody.vpn.data.Profile
import com.nawody.vpn.data.SshSettings
import com.nawody.vpn.engines.EngineSession
import com.nawody.vpn.engines.TunnelEngine
import com.nawody.vpn.engines.ssh.SshTunnel
import com.nawody.vpn.vpn.TunnelPhase
import com.nawody.vpn.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress

/**
 * First Android TUN-backed engine. Supports only share-link / JSON formats
 * understood by the pinned libXray converter; other VPN families are rejected.
 */
class XrayTunnelEngine : TunnelEngine {
    override val id: String = "xray"
    @Volatile private var activeSession: XraySession? = null

    override fun supports(profile: Profile): Boolean = profile.protocol in SUPPORTED_PROTOCOLS

    override suspend fun connect(
        context: Context,
        vpnService: VpnService,
        profile: Profile
    ): EngineSession = withContext(Dispatchers.IO) {
        require(supports(profile)) { "Ce profil ne peut pas être traité par le moteur Xray." }
        disconnect()

        // À lire avant de créer le VPN : DNS de l'opérateur, pour trouver l'adresse du serveur.
        val dnsEndpoint = systemDns(context)
        val logFile = XrayLog.file(context).apply { delete() }

        var tun: ParcelFileDescriptor? = null
        var ssh: SshTunnel? = null
        var udp = false
        try {
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            progress("NAWODY $version : préparation de la configuration…", profile)
            var projection = if (profile.protocol == "SSH") {
                val settings = SshSettings.parse(profile.rawConfig)
                udp = settings.udpgwPort > 0
                if (settings.dnsttDomain.isBlank()) {
                    ServerCheck.run(settings.entryHost, settings.entryPort) { progress(it, profile) }
                }
                val tunnel = SshTunnel.open(context, settings) { progress(it, profile) }
                ssh = tunnel
                tunnel.outboundProjection()
            } else {
                XrayCoreBridge.convertShareLinksToXrayJson(VmessLink.normalize(profile.rawConfig))
            }
            if (ssh == null) {
                progress("Réglages du lien : ${DnsFallback.describe(projection)}", profile)
                ServerCheck.target(projection)?.let { (name, port) ->
                    // L'adresse est résolue avant le VPN, puis donnée telle quelle au moteur.
                    var ip = runCatching {
                        InetAddress.getAllByName(name).let { all ->
                            (all.firstOrNull { it is Inet4Address } ?: all.first()).hostAddress
                        }
                    }.getOrNull()
                    if (ip == null) {
                        progress("DNS du réseau en échec. Essai avec un DNS public…", profile)
                        ip = DnsFallback.resolve(name)
                    }
                    val found = ip ?: error("adresse de $name introuvable sur ce réseau, même avec un DNS public.")
                    progress("Adresse de $name : $found", profile)
                    if (found != name) projection = DnsFallback.pin(projection, name, found)
                    ServerCheck.run(found, port) { progress(it, profile) }
                }
            }
            progress("Configuration convertie. Création de l’interface VPN…", profile)

            val builder = vpnService.Builder()
                .setSession("NAWODY VPN")
                .setMtu(XrayConfigFactory.DEFAULT_MTU)
                .addAddress("10.111.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addAddress("fd00:1111:2222::1", 128)
                .addRoute("::", 0)
            // Les connexions de l'application vers le serveur ne doivent pas repasser par le tunnel.
            builder.addDisallowedApplication(context.packageName)

            val establishedTun = builder.establish()
                ?: throw IllegalStateException("Android a refusé de créer l'interface TUN.")
            tun = establishedTun
            progress("Interface TUN créée. Protection des connexions…", profile)

            XrayCoreBridge.installSocketProtection { fd -> vpnService.protect(fd) }
            progress("Protection des sockets configurée. Configuration DNS…", profile)
            XrayCoreBridge.configureDns(dnsEndpoint)

            progress("Construction de la configuration du tunnel…", profile)
            val probe = ProbeInbound.random()
            val config = XrayConfigFactory.build(projection, establishedTun.fd, logFile.absolutePath, probe, tcpOnly = ssh != null, allowUdp = udp)
            progress("Vérification de la configuration Xray…", profile)
            XrayCoreBridge.validateConfig(config)

            progress("Démarrage du moteur Xray…", profile)
            XrayCoreBridge.start(config)
            progress("Vérification du démarrage Xray…", profile)
            check(XrayCoreBridge.isRunning()) { "Xray n'a pas confirmé son démarrage." }

            progress("Moteur Xray démarré. Vérification du trafic à effectuer.", profile)
            XraySession(establishedTun, probe, ssh).also { activeSession = it }
        } catch (error: Throwable) {
            VpnState.publish(
                TunnelPhase.CONNECTING,
                "Diagnostic Xray : ${error.javaClass.simpleName} — ${error.message ?: "erreur sans détail"}",
                profile.name
            )
            runCatching { XrayCoreBridge.stop() }
            runCatching { tun?.close() }
            runCatching { ssh?.close() }
            throw error
        }
    }

    private fun progress(message: String, profile: Profile) {
        VpnState.publish(TunnelPhase.CONNECTING, message, profile.name)
    }

    override suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            val session = activeSession
            activeSession = null
            session?.close()
            Unit
        }
    }

    private fun systemDns(context: Context): String {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val server = manager.getLinkProperties(manager.activeNetwork)?.dnsServers
            ?.firstOrNull { it is Inet4Address }?.hostAddress
        return server?.let { "$it:53" } ?: DNS_ENDPOINT
    }

    private class XraySession(
        private val tun: ParcelFileDescriptor,
        private val probe: ProbeInbound,
        private val ssh: SshTunnel?
    ) : EngineSession {
        @Volatile private var closed = false
        override val isConnected: Boolean get() = !closed && ssh?.isAlive != false

        override suspend fun measure(): Long? = withContext(Dispatchers.IO) { ConnectionProbe.run(probe, if (ssh?.isSlow == true) 30_000 else 10_000) }

        override suspend fun close() {
            if (closed) return
            closed = true
            withContext(Dispatchers.IO) {
                try {
                    XrayCoreBridge.stop()
                } finally {
                    runCatching { tun.close() }
                    runCatching { ssh?.close() }
                }
            }
        }
    }

    companion object {
        private const val DNS_ENDPOINT = "1.1.1.1:53"
        private val SUPPORTED_PROTOCOLS = setOf(
            "VLESS / Xray",
            "VMess / Xray",
            "Trojan / Xray",
            "Shadowsocks",
            "Xray JSON",
            "SSH"
        )
    }
}
