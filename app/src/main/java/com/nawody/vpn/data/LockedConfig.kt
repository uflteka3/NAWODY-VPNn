package com.nawody.vpn.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Fichier de configuration chiffré par mot de passe (AES-256-GCM, PBKDF2). */
object LockedConfig {
    private const val PREFIX = "nawody-locked:1:"
    private const val SALT = 16
    private const val IV = 12

    fun isLocked(text: String) = text.trim().startsWith(PREFIX)

    fun lock(text: String, password: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val data = cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(text.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.getEncoder().encodeToString(salt + iv + data)
    }

    fun unlock(locked: String, password: String): String {
        val packed = Base64.getDecoder().decode(locked.trim().removePrefix(PREFIX))
        require(packed.size > SALT + IV) { "Fichier incomplet" }
        val plain = cipher(
            Cipher.DECRYPT_MODE, password,
            packed.copyOfRange(0, SALT), packed.copyOfRange(SALT, SALT + IV)
        ).doFinal(packed.copyOfRange(SALT + IV, packed.size))
        return plain.toString(Charsets.UTF_8)
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        }
    }
}
