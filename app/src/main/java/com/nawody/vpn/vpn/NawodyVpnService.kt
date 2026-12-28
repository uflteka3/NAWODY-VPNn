package com.nawody.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.net.VpnService
import com.nawody.vpn.MainActivity
import com.nawody.vpn.R
import com.nawody.vpn.data.Profile
import com.nawody.vpn.engines.EngineSession
import com.nawody.vpn.engines.xray.XrayTunnelEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** Foreground owner of the Android VPN lifecycle. */
class NawodyVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val xrayEngine = XrayTunnelEngine()
    @Volatile private var connecting = false
    private var connectionJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> startConnection(intent, startId)
            ACTION_DISCONNECT -> stopConnection(startId)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startConnection(intent: Intent, startId: Int) {
        if (connecting) return
        val raw = intent.getStringExtra(EXTRA_RAW_CONFIG).orEmpty()
        val protocol = intent.getStringExtra(EXTRA_PROTOCOL).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        if (raw.isBlank() || protocol.isBlank()) {
            stopSelf(startId)
            return
        }

        connecting = true
        createNotificationChannel()
        startAsForeground(buildNotification("Connexion Xray en cours…"))
        VpnState.publish(TunnelPhase.CONNECTING, "Connexion en cours…", name)
        val previous = connectionJob
        connectionJob = serviceScope.launch {
            previous?.cancelAndJoin()
            val profile = Profile(UUID.randomUUID().toString(), name, protocol, raw, "NAWODY")
            try {
                var session = open(profile)
                connecting = false
                while (true) {
                    watch(session)
                    session = reconnect(profile)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val reason = if (error.message == "no valid outbound found") "ce lien n'est pas accepté par le moteur Xray."
                    else error.message ?: "erreur inconnue"
                val failure = "Échec VPN : $reason"
                updateNotification(failure)
                VpnState.publish(TunnelPhase.ERROR, failure)
                runCatching { xrayEngine.disconnect() }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            } finally {
                connecting = false
            }
        }
    }

    private suspend fun open(profile: Profile): EngineSession {
        val session = xrayEngine.connect(this, this, profile)
        VpnState.publish(TunnelPhase.CONNECTING, "Test de la connexion au serveur…")
        val millis = session.measure()
            ?: error("le serveur ne répond pas. Ouvre le Journal pour voir pourquoi.")
        updateNotification("Tunnel actif")
        VpnState.publish(TunnelPhase.ACTIVE, "Connecté • internet vérifié ($millis ms)")
        return session
    }

    /** Rend la main quand le tunnel ne répond plus. */
    private suspend fun watch(session: EngineSession) {
        var failures = 0
        while (failures < 2) {
            delay(if (failures == 0) 20_000L else 5_000L)
            if (!session.isConnected) return
            failures = if (session.measure() == null) failures + 1 else 0
        }
    }

    private suspend fun reconnect(profile: Profile): EngineSession {
        var last: Throwable? = null
        for (attempt in 1..MAX_RECONNECTS) {
            updateNotification("Connexion perdue, nouvel essai…")
            VpnState.publish(TunnelPhase.CONNECTING, "Connexion perdue. Essai $attempt sur $MAX_RECONNECTS…")
            runCatching { xrayEngine.disconnect() }
            delay(attempt * 3_000L)
            try {
                return open(profile)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                last = error
            }
        }
        throw last ?: IllegalStateException("reconnexion impossible")
    }

    private fun stopConnection(startId: Int) {
        VpnState.publish(TunnelPhase.STOPPING, "Arrêt en cours…")
        serviceScope.launch {
            connectionJob?.cancelAndJoin()
            connectionJob = null
            runCatching { xrayEngine.disconnect() }
            VpnState.publish(TunnelPhase.IDLE, "Aucun tunnel actif", null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "NAWODY VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "État du tunnel VPN NAWODY" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NawodyVpnService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return builder
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("NAWODY VPN")
            .setContentText(message.take(120))
            .setContentIntent(openApp)
            .setOngoing(message.contains("actif") || message.contains("Connexion"))
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Arrêter",
                    stopIntent
                ).build()
            )
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onRevoke() {
        serviceScope.launch {
            connectionJob?.cancelAndJoin()
            connectionJob = null
            runCatching { xrayEngine.disconnect() }
            VpnState.publish(TunnelPhase.IDLE, "Autorisation VPN révoquée", null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CONNECT = "com.nawody.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "com.nawody.vpn.action.DISCONNECT"
        const val EXTRA_RAW_CONFIG = "com.nawody.vpn.extra.RAW_CONFIG"
        const val EXTRA_PROTOCOL = "com.nawody.vpn.extra.PROTOCOL"
        const val EXTRA_NAME = "com.nawody.vpn.extra.NAME"
        private const val CHANNEL_ID = "nawody_vpn"
        private const val NOTIFICATION_ID = 701
        private const val MAX_RECONNECTS = 5
    }
}
