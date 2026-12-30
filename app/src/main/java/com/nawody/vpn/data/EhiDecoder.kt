package com.nawody.vpn.data

import android.util.Base64
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.KeyParameter
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Décode les configs HTTP Injector (`.ehi`) : conteneur à préfixes de
 * longueur, deux couches AES-CBC, XXTEA, puis JSON clair (bypass) ou
 * coffre Argon2id/ChaCha20-Poly1305 (verrouillé).
 */
object EhiDecoder {

    private val L1 = hex("7e1210f7aab956f7a668bda6e57feddb7f84ad840aef8d27b1b969959be3ab6c")
    private val L2 = hex("b2bc617c32d8b9eb1943a5ffa8051eea")
    private val XXTEA = "null=V5kU5+FFrY\u0000".toByteArray(Charsets.ISO_8859_1)

    private val BYPASS_IVS = listOf(
        hex("221d572349555f1d112133236b1f4a3f"),
        hex("5543494c53443e3f4a6a4539384e776a"),
        hex("374c2541575e4d531a3c327b75431e5f")
    )
    private val STANDARD_IVS = listOf(
        hex("2c5d1147bbad422b3b334d4d235f1a53"),
        hex("522b01433a5e8b2fc7549e1ad368e541"),
        hex("337a1035aaedf3458ca167e92d74b839")
    )

    private const val CUSTOM = "RkLC2QaVMPYgGJW/A4f7qzDb9e+t6Hr0Zp8OlNyjuxKcTw1o5EIimhBn3UvdSFXs"
    private const val STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun decode(bytes: ByteArray): JSONObject {
        val payload = container(bytes) ?: throw IllegalArgumentException("Conteneur .ehi illisible")
        var config: JSONObject? = null
        var bypass = false

        for ((index, iv) in (BYPASS_IVS + STANDARD_IVS).withIndex()) {
            val parsed = runCatching {
                val layer1 = unpad(cbc(payload, L1, iv, false))
                val parts = layer1.toString(Charsets.UTF_8).split(":")
                require(parts.size >= 3) { "structure" }
                val layer2 = unpad(cbc(base64(parts[0]), L2, base64(parts[0]).copyOf(16), false)
                    .also { _ -> })
                layer2
            }
            if (parsed.isSuccess) {
                val text = runCatching {
                    val layer1 = unpad(cbc(payload, L1, iv, false))
                    val parts = layer1.toString(Charsets.UTF_8).split(":")
                    val iv2 = base64(parts[0])
                    val layer2 = unpad(cbc(base64(parts[2]), L2, iv2, false))
                    val plain = Xxtea.decrypt(layer2, XXTEA)
                    val start = plain.indexOfFirst { it == '{'.code.toByte() }
                    plain.copyOfRange(start, plain.size).toString(Charsets.UTF_8)
                }.getOrNull() ?: continue
                config = runCatching { JSONObject(text) }.getOrNull() ?: continue
                bypass = index < BYPASS_IVS.size
                break
            }
        }

        val opened = config ?: throw IllegalArgumentException("Couches .ehi non ouvertes")
        if (bypass) return opened

        val salt = opened.optString("configSalt", "EVZJNI")
        val sealed = xor(opened.optString("configData"), salt)
            ?: throw IllegalArgumentException("Charge interne .ehi absente")
        val raw = base64(sealed)
        require(raw.size > 50) { "Charge interne .ehi trop courte" }

        val timeCost = intLE(raw, 1, 4)
        val memoryCost = intLE(raw, 5, 4)
        val parallelism = raw[9].toInt() and 0xFF
        require(timeCost in 1..10 && memoryCost in 8..262144 && parallelism in 1..8) {
            "Paramètres Argon2 hors limites"
        }

        val generator = Argon2BytesGenerator()
        generator.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withSalt(raw.copyOfRange(0x0A, 0x1A))
                .withParallelism(parallelism)
                .withMemoryAsKB(memoryCost)
                .withIterations(timeCost)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .build()
        )
        val key = ByteArray(32)
        generator.generateBytes(masterKey(opened), key)

        val cipher = ChaCha20Poly1305()
        cipher.init(
            false,
            AEADParameters(
                KeyParameter(key), 128,
                raw.copyOfRange(0x1A, 0x32),
                raw.copyOfRange(0, 0x1A)
            )
        )
        val body = raw.copyOfRange(0x32, raw.size - 16)
        val out = ByteArray(cipher.getOutputSize(body.size))
        var written = cipher.processBytes(body, 0, body.size, out, 0)
        written += cipher.doFinal(out, written)

        val json = JSONObject(out.copyOf(written).toString(Charsets.UTF_8))
        val cleaned = JSONObject()
        json.keys().forEach { key ->
            val value = json.optString(key)
            val decoded = if (key == "configMessage") message(value) else xor(value, salt)
            cleaned.put(key, decoded ?: value)
        }
        return cleaned
    }

    private fun container(data: ByteArray): ByteArray? = runCatching {
        var position = 0
        fun utf(): String {
            val length = ((data[position].toInt() and 0xFF) shl 8) or (data[position + 1].toInt() and 0xFF)
            position += 2
            val value = data.copyOfRange(position, position + length)
            position += length
            return value.toString(Charsets.UTF_8)
        }
        utf(); position += 8
        utf(); position += 8
        val length = ((data[position].toInt() and 0xFF) shl 24) or
            ((data[position + 1].toInt() and 0xFF) shl 16) or
            ((data[position + 2].toInt() and 0xFF) shl 8) or
            (data[position + 3].toInt() and 0xFF)
        position += 12
        data.copyOfRange(position, position + length)
    }.getOrNull()

    private fun xor(ciphertext: String?, key: String): String? {
        if (ciphertext.isNullOrBlank()) return ciphertext
        return runCatching {
            val reversed = ciphertext.reversed().replace("?", "")
                .let { if (it.length % 4 == 0) it else it + "=".repeat(4 - it.length % 4) }
            var hexText = Base64.decode(
                String(Base64.decode(reversed, Base64.NO_WRAP)).translate(), Base64.NO_WRAP
            ).toString(Charsets.US_ASCII)
            if (hexText.length % 2 == 1) hexText = "0$hexText"
            val raw = ByteArray(hexText.length / 2) {
                hexText.substring(it * 2, it * 2 + 2).toInt(16).toByte()
            }
            val out = ByteArrayOutputStream()
            raw.forEachIndexed { index, byte ->
                val plain = (byte.toInt() xor key[index % key.length].code).toByte()
                if (plain.toInt() != 0) out.write(plain.toInt())
            }
            out.toString(Charsets.UTF_8.name())
        }.getOrNull()
    }

    private fun message(ciphertext: String?): String? {
        if (ciphertext.isNullOrBlank()) return ciphertext
        return runCatching {
            val raw = base64(ciphertext)
            val text = raw.toString(Charsets.UTF_8)
            val chars = text.toByteArray(Charsets.UTF_16BE)
            val key = "EHIMSG"
            val out = ByteArray(chars.size) { index ->
                (chars[index].toInt() xor key[(index / 2) % key.length].code.toByte()).toByte()
            }
            out.toString(Charsets.UTF_16BE)
        }.getOrNull()
    }

    private fun masterKey(config: JSONObject): ByteArray {
        val joined = listOf(
            "configAesKey", "configIdentifier", "configSalt", "configTimestamp",
            "configExpiryTimestamp", "lockModes", "lockModesHash", "configHwid",
            "configLockMobileOperatorId"
        ).joinToString("") { config.optString(it, "") }
        return MessageDigest.getInstance("SHA-256").digest(joined.toByteArray(Charsets.UTF_8))
    }

    private fun String.translate(): String =
        map { char -> CUSTOM.indexOf(char).takeIf { it >= 0 }?.let { STD[it] } ?: char }
            .joinToString("")

    private fun cbc(data: ByteArray, key: ByteArray, iv: ByteArray, encrypt: Boolean): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"), IvParameterSpec(iv)
        )
        return cipher.doFinal(data)
    }

    private fun unpad(data: ByteArray): ByteArray {
        val pad = data.lastOrNull()?.toInt()?.takeIf { it in 1..16 } ?: return data
        return data.copyOf(data.size - pad)
    }

    private fun base64(text: String): ByteArray {
        val padded = if (text.length % 4 == 0) text else text + "=".repeat(4 - text.length % 4)
        return Base64.decode(padded, Base64.NO_WRAP)
    }

    private fun intLE(data: ByteArray, offset: Int, size: Int): Int {
        var value = 0
        for (index in 0 until size) value = value or ((data[offset + index].toInt() and 0xFF) shl (8 * index))
        return value
    }

    private fun hex(value: String) =
        ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun toSpec(decoded: JSONObject): TunnelSpec? {
        val host = decoded.optString("sshHost").takeIf { it.isNotBlank() } ?: return null
        val payload = decoded.optString("payload").takeIf { it.isNotBlank() }
        val sni = decoded.optString("sshSni").takeIf { it.isNotBlank() }
        return TunnelSpec(
            serverHost = host,
            serverPort = decoded.optString("sshPort").toIntOrNull() ?: 22,
            sshUser = decoded.optString("sshUser").takeIf { it.isNotBlank() },
            sshPassword = decoded.optString("sshPassword").takeIf { it.isNotBlank() },
            tls = if (sni != null) TlsMode.SNI else TlsMode.NONE,
            sniHost = sni,
            inject = if (payload == null) InjectMode.NORMAL else InjectMode.FRONT,
            payload = payload,
            proxyHost = decoded.optString("proxyHost").takeIf { it.isNotBlank() },
            proxyPort = decoded.optString("proxyPort").toIntOrNull()
        )
    }
}
