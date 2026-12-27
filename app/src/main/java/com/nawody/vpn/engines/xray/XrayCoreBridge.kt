package com.nawody.vpn.engines.xray

import libXray.DialerController
import libXray.LibXray
import org.json.JSONObject

/**
 * Thin adapter over the pinned XTLS libXray Android AAR.
 *
 * Call from Dispatchers.IO: invoke() crosses into the native Go/Xray runtime.
 * This bridge deliberately does not claim that a VPN is connected; the Android
 * VpnService/TUN lifecycle must be established by the engine before runXray.
 */
object XrayCoreBridge {
    private const val API_VERSION = 3
    @Volatile private var socketProtector: ((Int) -> Boolean)? = null
    @Volatile private var dialerRegistered = false

    // libXray retains this single controller for the lifetime of the process.
    // The callback reads the latest protector so a new VpnService instance can replace it.
    private val dialerController: DialerController by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        object : DialerController {
            override fun protectFd(fd: Long): Boolean =
                socketProtector?.invoke(fd.toInt()) ?: false
        }
    }

    /**
     * Installs/replaces Android's socket-protection callback. libXray receives
     * the controller exactly once; only its delegated protect function changes.
     */
    @Synchronized
    fun installSocketProtection(protect: (Int) -> Boolean) {
        socketProtector = protect
        if (!dialerRegistered) {
            LibXray.registerDialerController(dialerController)
            dialerRegistered = true
        }
    }

    /** Configure Go's process resolver before runXray; endpoint must be numeric IP:port. */
    fun configureDns(server: String) {
        check(dialerRegistered) { "Protection des sockets non initialisée" }
        LibXray.setDNS(dialerController, server)
    }

    /** Converts supported Xray share links into a validated Xray outbound projection. */
    fun convertShareLinksToXrayJson(shareText: String): String {
        require(shareText.isNotBlank()) { "Configuration vide" }
        val response = invoke(
            method = "convertShareLinksToXrayJson",
            payload = JSONObject().put("text", shareText)
        )
        return response.getJSONObject("data").toString()
    }

    /** Asks libXray/Xray-core to construct and validate a configuration without starting it. */
    fun validateConfig(xrayJson: String) {
        require(xrayJson.isNotBlank()) { "Configuration Xray vide" }
        invoke("testXray", JSONObject().put("xrayJson", xrayJson))
    }

    /** Starts a previously validated Xray configuration. The caller owns TUN and socket protection. */
    fun start(xrayJson: String) {
        require(xrayJson.isNotBlank()) { "Configuration Xray vide" }
        invoke("runXray", JSONObject().put("xrayJson", xrayJson))
    }

    fun stop() {
        try {
            invoke("stopXray", JSONObject())
        } finally {
            LibXray.resetDNS()
        }
    }

    fun isRunning(): Boolean {
        return invoke("getXrayState", JSONObject())
            .getJSONObject("data")
            .optBoolean("running", false)
    }

    fun version(): String {
        return invoke("xrayVersion", JSONObject())
            .getJSONObject("data")
            .optString("version")
    }

    private fun invoke(method: String, payload: JSONObject): JSONObject {
        val request = JSONObject()
            .put("apiVersion", API_VERSION)
            .put("method", method)
            .put("payload", payload)
        val response = JSONObject(LibXray.invoke(request.toString()))
        if (!response.optBoolean("success", false)) {
            val message = response.optString("error").ifBlank { "Erreur libXray inconnue" }
            throw IllegalStateException(message)
        }
        return response
    }
}
