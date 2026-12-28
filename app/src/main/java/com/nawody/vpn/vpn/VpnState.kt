package com.nawody.vpn.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TunnelPhase { IDLE, CONNECTING, ACTIVE, STOPPING, ERROR }

data class TunnelStatus(
    val phase: TunnelPhase = TunnelPhase.IDLE,
    val message: String = "Aucun tunnel actif",
    val profileName: String? = null
)

/** État partagé entre le service et l'interface : il survit à la recréation de l'écran. */
object VpnState {
    val status = MutableStateFlow(TunnelStatus())
    val log = MutableStateFlow<List<String>>(emptyList())

    fun publish(phase: TunnelPhase, message: String, profileName: String? = status.value.profileName) {
        status.value = TunnelStatus(phase, message, profileName)
        val time = SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date())
        log.value = (log.value + "$time  $message").takeLast(100)
    }
}
