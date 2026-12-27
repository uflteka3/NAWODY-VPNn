package com.nawody.vpn.engines.xray

import android.content.Context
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

        var tun: ParcelFileDescriptor? = null
        try {
            val projection = XrayCoreBridge.convertShareLinksToXrayJson(VmessLink.normalize(profile.rawConfig))
            val builder = vpnService.Builder()
                .setSession("NAWODY VPN")
                .setMtu(XrayConfigFactory.DEFAULT_MTU)
                .addAddress("10.111.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addAddress("fd00:1111:2222::1", 128)
                .addRoute("::", 0)

            val establishedTun = builder.establish()
                ?: throw IllegalStateException("Android a refusé de créer l'interface TUN.")
            tun = establishedTun

            XrayCoreBridge.installSocketProtection { fd -> vpnService.protect(fd) }
            XrayCoreBridge.configureDns(DNS_ENDPOINT)
            val config = XrayConfigFactory.build(projection, establishedTun.fd)
            XrayCoreBridge.validateConfig(config)
            XrayCoreBridge.start(config)
            check(XrayCoreBridge.isRunning()) { "Xray n'a pas confirmé son démarrage." }

            XraySession(establishedTun).also { activeSession = it }
        } catch (error: Throwable) {
            runCatching { XrayCoreBridge.stop() }
            runCatching { tun?.close() }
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

    private class XraySession(
        private val tun: ParcelFileDescriptor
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
