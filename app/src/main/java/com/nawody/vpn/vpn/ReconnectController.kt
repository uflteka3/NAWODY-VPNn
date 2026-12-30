package com.nawody.vpn.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Surveille le réseau physique. Tant qu'aucune reconnexion n'aboutit,
 * le TUN reste en place : le trafic est bloqué, il ne fuit pas.
 */
class ReconnectController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val reconnect: suspend (reason: String) -> Unit,
    private val maxAttempts: Int = 8
) {
    private var job: Job? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = manager.getNetworkCapabilities(network) ?: return
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                retry("changement de réseau")
            }
            override fun onLost(network: Network) = retry("réseau perdu")
        }
        callback = cb
        runCatching {
            manager.registerDefaultNetworkCallback(cb)
        }
    }

    private fun retry(reason: String) {
        if (job?.isActive == true) return
        job = scope.launch {
            var attempt = 0
            while (attempt < maxAttempts) {
                attempt++
                delay(1_000L * attempt)
                val done = runCatching { reconnect("$reason (essai $attempt)") }.isSuccess
                if (done) return@launch
            }
        }
    }

    fun stop() {
        job?.cancel()
        callback?.let { cb -> runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) } }
        callback = null
    }
}
