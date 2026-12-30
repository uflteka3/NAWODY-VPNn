package com.nawody.vpn.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Décode les configs DarkTunnel (`.dark`, `darktunnel://`) : base64url ->
 * MessagePack derrière AES-CFB, avec un bloc `encryptedLockedConfig` dont
 * les sous-valeurs sont elles aussi chiffrées. Constantes du protocole.
 */
object DarkTunnelDecoder {

    private val KEY_256 = "\$B&E)H@McQfThWmZq4t7w!z%C*F-JaNd".toByteArray(Charsets.ISO_8859_1)
    private val KEY_192 = "F)J@NcRfUjXn2r4u7x!A%D*G".toByteArray(Charsets.ISO_8859_1)
    private val IV = hex("232e39185523184a5723586242200e05")

    fun sniff(raw: String): Boolean {
        val payload = strip(raw) ?: return false
        val decoded = runCatching { base64Url(payload) }.getOrNull() ?: return false
        val head = decoded.copyOf(minOf(4096, decoded.size)).toString(Charsets.ISO_8859_1)
        return head.contains("encryptedLockedConfig") || head.contains("TunnelConfig")
    }

    fun decode(raw: String): JSONObject {
        val payload = strip(raw) ?: throw IllegalArgumentException("Charge DarkTunnel vide")
        val bytes = base64Url(payload)

        val asText = bytes.toString(Charsets.UTF_8)
        val outer = if (asText.trimStart().startsWith("{")) JSONObject(asText) else null

        val profile: Map<String, Any?> = if (outer != null && outer.has("encryptedLockedConfig")) {
            val locked = MsgPack.decode(cfb(base64Url(outer.getString("encryptedLockedConfig")), KEY_256))
                as? Map<*, *> ?: throw IllegalArgumentException("Enveloppe interne illisible")
            val normalized = linkedMapOf<String, Any?>()
            locked.forEach { (key, value) -> normalized[key.toString()] = value }
            normalized
        } else {
            val unlocked = MsgPack.decode(cfb(bytes, KEY_256)) as? Map<*, *>
                ?: throw IllegalArgumentException("Ce fichier n'est pas une config DarkTunnel")
            val normalized = linkedMapOf<String, Any?>()
            unlocked.forEach { (key, value) -> normalized[key.toString()] = value }
            normalized
        }

        if (profile.keys.none { it.endsWith("TunnelConfig") || it == "EncryptedLockedConfig" }) {
            throw IllegalArgumentException("Aucun bloc de tunnel dans la config")
        }

        val cleaned = clean(profile) as Map<*, *>
        return JSONObject(toJson(cleaned))
    }

    private fun clean(value: Any?): Any? = when (value) {
        is Map<*, *> -> value.entries.associate { (key, item) ->
            val name = key.toString()
            name to if (name.startsWith("Encrypted") && item is ByteArray) {
                runCatching { cfb(item, KEY_192) }.getOrDefault(item)
            } else clean(item)
        }
        is List<*> -> value.map { clean(it) }
        is ByteArray -> if (value.isEmpty()) "" else {
            val text = value.toString(Charsets.UTF_8)
            if (text.all { it.code !in 0..8 && it.code != 11 && it.code != 12 && it.code in 14..0x10FFFF }) text else value
        }
        else -> value
    }

    private fun toJson(value: Any?): Any = when (value) {
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (key, item) -> put(key.toString(), toJson(item)) }
        }
        is List<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
        is ByteArray -> Base64.encodeToString(value, Base64.NO_WRAP)
        null -> JSONObject.NULL
        else -> value
    }

    private fun strip(raw: String): String? {
        var text = raw.trim()
        if (text.startsWith("darktunnel://")) text = text.removePrefix("darktunnel://")
        else if (text.contains("://")) text = text.substringAfter("://")
        text = text.filterNot { it.isWhitespace() }.removePrefix("/")
        return text.takeIf { it.isNotEmpty() }
    }

    private fun base64Url(text: String): ByteArray {
        val padded = text.replace('-', '+').replace('_', '/')
            .let { if (it.length % 4 == 0) it else it + "=".repeat(4 - it.length % 4) }
        return Base64.decode(padded, Base64.NO_WRAP)
    }

    private fun cfb(data: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CFB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(IV))
        return cipher.doFinal(data)
    }

    private fun hex(value: String): ByteArray =
        ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** Extrait les champs SSH/payload d'une config décodée, quel que soit le bloc. */
    fun toSpec(decoded: JSONObject): TunnelSpec? {
        val blocks = buildList {
            decoded.keys().forEach { key ->
                val value = decoded.opt(key)
                if (value is JSONObject) add(value)
            }
            add(decoded)
        }
        fun pick(vararg names: String): String? {
            blocks.forEach { block ->
                names.forEach { name ->
                    block.optString(name).takeIf { it.isNotBlank() && it != "null" }?.let { return it }
                }
            }
            return null
        }
        val host = pick("sshHost", "host", "server", "serverHost", "hostname") ?: return null
        val port = pick("sshPort", "port", "serverPort")?.toIntOrNull() ?: 22
        return TunnelSpec(
            serverHost = host,
            serverPort = port,
            sshUser = pick("sshUser", "username", "user"),
            sshPassword = pick("sshPassword", "password", "pass"),
            tls = if (pick("injectMode", "mode")?.contains("sni", true) == true ||
                pick("sni", "sniHost", "bugHost", "host") != null) TlsMode.SNI else TlsMode.NONE,
            sniHost = pick("sni", "sniHost", "bugHost"),
            inject = when (pick("injectMode", "mode")?.lowercase()) {
                "front" -> InjectMode.FRONT
                "back" -> InjectMode.BACK
                "split" -> InjectMode.SPLIT
                "doublesplit" -> InjectMode.DOUBLE_SPLIT
                else -> if (pick("payload").isNullOrBlank()) InjectMode.NORMAL else InjectMode.NORMAL
            },
            payload = pick("payload", "sshPayload"),
            proxyHost = pick("proxyHost", "proxy"),
            proxyPort = pick("proxyPort")?.toIntOrNull()
        )
    }
}
