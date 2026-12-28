package com.nawody.vpn.engines

import android.content.Context
import android.net.VpnService
import com.nawody.vpn.data.Profile

/** Contrat commun pour les futurs adaptateurs de moteurs VPN. */
interface TunnelEngine {
    val id: String
    fun supports(profile: Profile): Boolean
    suspend fun connect(context: Context, vpnService: VpnService, profile: Profile): EngineSession
    suspend fun disconnect()
}

interface EngineSession {
    val isConnected: Boolean
    /** Durée d'un aller-retour réel à travers le serveur en ms, ou null s'il ne répond pas. */
    suspend fun measure(): Long?
    suspend fun close()
}

class EngineRegistry(private val engines: List<TunnelEngine>) {
    fun engineFor(profile: Profile): TunnelEngine? = engines.firstOrNull { it.supports(profile) }
}
