package com.nawody.vpn.engines.ssh

import android.content.Context
import com.nawody.vpn.data.SshSettings
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Client SlowDNS (dnstt, domaine public), compilé par la CI et livré comme
 * bibliothèque native pour pouvoir être exécuté. Il ouvre un port local qui
 * mène au serveur SSH à travers des requêtes DNS.
 */
class Dnstt private constructor(private val process: Process, val port: Int) : AutoCloseable {
    val isAlive: Boolean get() = runCatching { process.exitValue() }.isFailure

    override fun close() {
        process.destroy()
    }

    companion object {
        fun arguments(settings: SshSettings, port: Int): List<String> {
            val resolver = settings.dnsttResolver.ifBlank { "8.8.8.8" }
            val transport = when {
                resolver.startsWith("https://") -> listOf("-doh", resolver)
                resolver.startsWith("dot://") -> listOf("-dot", resolver.removePrefix("dot://"))
                else -> {
                    val (host, dnsPort) = SshSettings.splitAddress(resolver, 53)
                    listOf("-udp", "$host:$dnsPort")
                }
            }
            return transport + listOf("-pubkey", settings.dnsttKey, settings.dnsttDomain, "127.0.0.1:$port")
        }

        fun start(context: Context, settings: SshSettings, report: (String) -> Unit): Dnstt {
            val binary = File(context.applicationInfo.nativeLibraryDir, "libdnstt.so")
            check(binary.exists()) { "Moteur SlowDNS absent de cette version." }
            val port = ServerSocket(0).use { it.localPort }
            val process = ProcessBuilder(listOf(binary.absolutePath) + arguments(settings, port))
                .redirectErrorStream(true)
                .start()
            var shown = 0
            thread(isDaemon = true) {
                // La sortie doit être vidée ; seules les premières lignes vont au Journal.
                runCatching {
                    process.inputStream.bufferedReader().forEachLine {
                        if (shown++ < 15) report("SlowDNS : ${it.take(200)}")
                    }
                }
            }
            val dnstt = Dnstt(process, port)
            Thread.sleep(1_000)
            if (!dnstt.isAlive) {
                Thread.sleep(200)
                error("SlowDNS s'est arrêté : vérifie le domaine, la clé publique et le DNS.")
            }
            report("SlowDNS démarré.")
            return dnstt
        }
    }
}
