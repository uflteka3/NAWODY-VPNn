package com.nawody.vpn.engines.ssh

import android.content.Context
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.nawody.vpn.data.SshSettings
import org.json.JSONArray
import org.json.JSONObject

/** Session SSH exposée à Xray sous la forme d'un proxy SOCKS local. */
class SshTunnel private constructor(
    private val session: Session,
    private val socks: SocksServer
) : AutoCloseable {

    val isAlive: Boolean get() = session.isConnected

    /** Même format que la conversion d'un lien Xray. */
    fun outboundProjection(): String = JSONObject().put(
        "outbounds",
        JSONArray().put(
            JSONObject()
                .put("protocol", "socks")
                .put("tag", "proxy")
                .put("settings", JSONObject().put("servers", JSONArray().put(
                    JSONObject()
                        .put("address", "127.0.0.1")
                        .put("port", socks.port)
                        .put("users", JSONArray().put(
                            JSONObject().put("user", socks.user).put("pass", socks.password)
                        ))
                )))
        )
    ).toString()

    override fun close() {
        socks.close()
        session.disconnect()
    }

    companion object {
        fun open(context: Context, settings: SshSettings, report: (String) -> Unit): SshTunnel {
            val jsch = JSch()
            jsch.hostKeyRepository = KnownHosts(context)
            val session = jsch.getSession(settings.user, settings.host, settings.port)
            session.setPassword(settings.password)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
            session.setProxy(TunnelTransport(settings, report))
            session.serverAliveInterval = 30_000
            try {
                session.connect(20_000)
                report("SSH connecté et authentifié.")
                val socks = SocksServer(session, settings.udpgwPort)
                socks.start()
                return SshTunnel(session, socks)
            } catch (error: Throwable) {
                session.disconnect()
                throw error
            }
        }
    }
}
