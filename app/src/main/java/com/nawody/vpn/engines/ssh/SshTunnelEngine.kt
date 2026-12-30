package com.nawody.vpn.engines.ssh

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.nawody.vpn.data.Profile
import com.nawody.vpn.engines.EngineSession
import com.nawody.vpn.engines.TunnelEngine
import com.nawody.vpn.engines.xray.XrayCoreBridge
import com.nawody.vpn.tunnel.Socks5Server
import com.nawody.vpn.tunnel.TransportStack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Socket

/**
 * Tunnel SSH avec transport injectable (TLS/SNI, payload HTTP, proxy).
 * Le trafic TUN est dirigé par Xray vers un SOCKS5 local adossé aux
 * canaux SSH, ce qui évite un second moteur tun2socks.
 */
class SshTunnelEngine : TunnelEngine {
    override val id: String = "ssh"
    @Volatile private var active: SshSession? = null

    override fun supports(profile: Profile): Boolean =
        profile.protocol == "SSH" && profile.spec != null

    override suspend fun connect(
        context: Context,
        vpnService: VpnService,
        profile: Profile
    ): EngineSession = withContext(Dispatchers.IO) {
        val spec = requireNotNull(profile.spec) { "Profil SSH sans paramètres" }.validate()
        disconnect()

        val network = findPhysicalNetwork(context)
        vpnService.setUnderlyingNetworks(arrayOf(network))
        var tun: ParcelFileDescriptor? = null
        var socks: Socks5Server? = null
        var session: Session? = null

        try {
            val jsch = JSch()
            session = jsch.getSession(spec.sshUser ?: "", spec.serverHost, spec.serverPort)
            (spec.sshPassword ?: "").takeIf { it.isNotEmpty() }?.let { session.setPassword(it) }
            session.setConfig("StrictHostKeyChecking", "no")
            session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
            session.serverAliveInterval = 20_000
            session.serverAliveCountMax = 3
            session.timeout = 20_000
            session.setSocketFactory(TransportSocketFactory(spec) { vpnService.protect(it) })
            session.connect()

            val liveSession = session
            socks = Socks5Server { host, port ->
                val channel = liveSession.openChannel("direct-tcpip") as com.jcraft.jsch.ChannelDirectTCPIP
                channel.setHost(host)
                channel.setPort(port)
                channel.setInputStream(null)
                channel.setOutputStream(null)
                channel.connect(15_000)
                ChannelSocket(channel)
            }
            val socksPort = socks.start()

            val builder = vpnService.Builder()
                .setSession("NAWODY VPN")
                .setMtu(MTU)
                .addAddress("10.111.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addAddress("fd00:1111:2222::1", 128)
                .addRoute("::", 0)
            val established = builder.establish()
                ?: throw IllegalStateException("Android a refusé de créer le TUN.")
            tun = established

            XrayCoreBridge.installSocketProtection { fd -> vpnService.protect(fd) }
            XrayCoreBridge.configureDns("1.1.1.1:53")
            val config = XraySocksTunConfig.build(established.fd, interfaceName(context, network), socksPort)
            XrayCoreBridge.validateConfig(config)
            XrayCoreBridge.start(config)
            check(XrayCoreBridge.isRunning()) { "Xray n'a pas confirmé son démarrage." }

            SshSession(established, vpnService, socks, session).also { active = it }
        } catch (error: Throwable) {
            runCatching { XrayCoreBridge.stop() }
            runCatching { session?.disconnect() }
            runCatching { socks?.stop() }
            runCatching { tun?.close() }
            vpnService.setUnderlyingNetworks(null)
            throw error
        }
    }

    override suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            val session = active
            active = null
            session?.close()
            Unit
        }
    }

    /** Socket fourni à JSch : la chaîne de transport est déjà montée. */
    private class TransportSocketFactory(
        private val spec: com.nawody.vpn.data.TunnelSpec,
        private val protect: (Socket) -> Boolean
    ) : SocketFactory {
        override fun createSocket(host: String, port: Int): Socket =
            TransportStack.open(spec, protect)

        override fun getInputStream(socket: Socket) = socket.getInputStream()
        override fun getOutputStream(socket: Socket) = socket.getOutputStream()
    }

    /** Adapte un ChannelDirectTCPIP en Socket pour le SOCKS5. */
    private class ChannelSocket(private val channel: com.jcraft.jsch.ChannelDirectTCPIP) : Socket() {
        private val input = channel.inputStream
        private val output = channel.outputStream
        override fun getInputStream() = input
        override fun getOutputStream() = output
        override fun close() {
            runCatching { channel.disconnect() }
            super.close()
        }
        override fun isClosed(): Boolean = !channel.isConnected
    }

    private class SshSession(
        private val tun: ParcelFileDescriptor,
        private val vpnService: VpnService,
        private val socks: Socks5Server,
        private val session: Session
    ) : EngineSession {
        @Volatile private var closed = false
        override val isConnected: Boolean get() = !closed

        override suspend fun close() {
            if (closed) return
            closed = true
            withContext(Dispatchers.IO) {
                runCatching { XrayCoreBridge.stop() }
                runCatching { socks.stop() }
                runCatching { session.disconnect() }
                runCatching { tun.close() }
                vpnService.setUnderlyingNetworks(null)
            }
        }
    }

    private fun interfaceName(context: Context, network: Network): String =
        context.getSystemService(ConnectivityManager::class.java)
            .getLinkProperties(network)?.interfaceName
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Interface réseau physique introuvable.")

    private fun findPhysicalNetwork(context: Context): Network {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        manager.activeNetwork?.let { active ->
            val caps = manager.getNetworkCapabilities(active)
            if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) return active
        }
        return manager.allNetworks.firstOrNull { candidate ->
            val caps = manager.getNetworkCapabilities(candidate) ?: return@firstOrNull false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: throw IllegalStateException("Aucun réseau physique disponible.")
    }

    companion object { private const val MTU = 1500 }
}
