package com.nawody.vpn.engines.dnstt

/** Pont vers l'AAR gomobile de dnstt (compilé comme libXray). */
object DnsttBridge {

    private var port = -1

    @Synchronized
    fun start(domain: String, publicKey: String, dohResolver: String?): Int {
        stop()
        port = Dnstt.run(domain, publicKey, dohResolver.orEmpty())
        check(port > 0) { "dnstt n'a pas ouvert de proxy local." }
        return port
    }

    @Synchronized
    fun stop() {
        if (port > 0) runCatching { Dnstt.stop() }
        port = -1
    }

    val isRunning: Boolean get() = port > 0
}
