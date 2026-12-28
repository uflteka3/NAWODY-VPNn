package com.nawody.vpn.engines.xray

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.nawody.vpn.data.Profile
import com.nawody.vpn.engines.EngineSession
import com.nawody.vpn.engines.TunnelEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

        val network = findPhysicalNetwork(context)
        val interfaceName = context.getSystemService(ConnectivityManager::class.java)
            .getLinkProperties(network)?.interfaceName
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Impossible de déterminer l'interface réseau physique.")
        vpnService.setUnderlyingNetworks(arrayOf(network))

        var tun: ParcelFileDescriptor? = null
        try {
            val projection = XrayCoreBridge.convertShareLinksToXrayJson(profile.rawConfig)
            val builder = vpnService.Builder()
                .setSession("NAWODY VPN")
                .setMtu(XrayConfigFactory.DEFAULT_MTU)
                .addAddress("10.111.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .addAddress("fd00:1111:2222::1", 128)
                .addRoute("::", 0)

            val establishedTun = builder.establish()
                ?: throw IllegalStateException("Android a refusé de créer l'interface TUN.")
            tun = establishedTun

            XrayCoreBridge.installSocketProtection { fd -> vpnService.protect(fd) }
            XrayCoreBridge.configureDns(DNS_ENDPOINT)
            val config = XrayConfigFactory.build(projection, establishedTun.fd, interfaceName)
            XrayCoreBridge.validateConfig(config)
            XrayCoreBridge.start(config)
            check(XrayCoreBridge.isRunning()) { "Xray n'a pas confirmé son démarrage." }

            XraySession(establishedTun, vpnService).also { activeSession = it }
        } catch (error: Throwable) {
            runCatching { XrayCoreBridge.stop() }
            runCatching { tun?.close() }
            vpnService.setUnderlyingNetworks(null)
            throw error
        }
    }

    override suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            val session = activeSession
            activeSession = null
            session?.close()
            Unit
        }
    }

    private fun findPhysicalNetwork(context: Context): Network {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val active = manager.activeNetwork
        if (active != null) {
            val caps = manager.getNetworkCapabilities(active)
            val iface = manager.getLinkProperties(active)?.interfaceName
            if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                !iface.isNullOrBlank()
            ) return active
        }

        val candidates = manager.allNetworks.mapNotNull { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) return@mapNotNull null
            val iface = manager.getLinkProperties(network)?.interfaceName
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Triple(network, caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED), iface)
        }
        return candidates.maxByOrNull { if (it.second) 1 else 0 }?.first
            ?: throw IllegalStateException("Aucun réseau physique Internet disponible.")
    }

    private class XraySession(
        private val tun: ParcelFileDescriptor,
        private val vpnService: VpnService
    ) : EngineSession {
        @Volatile private var closed = false
        override val isConnected: Boolean get() = !closed

        override suspend fun close() {
            if (closed) return
            closed = true
            withContext(Dispatchers.IO) {
                try {
                    XrayCoreBridge.stop()
                } finally {
                    runCatching { tun.close() }
                    vpnService.setUnderlyingNetworks(null)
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
            "Xray JSON"
        )
    }
}
