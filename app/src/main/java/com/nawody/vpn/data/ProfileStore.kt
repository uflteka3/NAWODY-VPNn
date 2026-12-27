package com.nawody.vpn.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stockage local chiffré avec une clé AES-GCM non exportable conservée dans Android Keystore.
 * Les données restent locales à l'application ; aucune synchronisation réseau n'est effectuée.
 */
class ProfileStore(context: Context) {
    private val preferences = context.getSharedPreferences("nawody_profiles", Context.MODE_PRIVATE)

    fun load(): List<Profile> {
        val encoded = preferences.getString(DATA_KEY, null) ?: return emptyList()
        return try {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > IV_LENGTH) { "Données chiffrées tronquées" }
            val iv = packed.copyOfRange(0, IV_LENGTH)
            val ciphertext = packed.copyOfRange(IV_LENGTH, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            val json = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            val array = JSONArray(json)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(Profile(
                        id = item.getString("id"),
                        name = item.getString("name"),
                        protocol = item.getString("protocol"),
                        rawConfig = item.getString("rawConfig"),
                        source = item.getString("source")
                    ))
                }
            }
        } catch (error: Exception) {
            // Ne pas assimiler une clé perdue à une liste vide : cela pourrait écraser les données.
            throw IllegalStateException("Profils chiffrés illisibles ; données locales conservées.", error)
        }
    }

    fun save(profiles: List<Profile>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            array.put(JSONObject().apply {
                put("id", profile.id)
                put("name", profile.name)
                put("protocol", profile.protocol)
                put("rawConfig", profile.rawConfig)
                put("source", profile.source)
            })
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(array.toString().toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        check(preferences.edit().putString(DATA_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()) {
            "Impossible d'enregistrer les profils"
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return generator.generateKey()
    }

    private companion object {
        const val DATA_KEY = "encrypted_profiles"
        const val KEY_ALIAS = "nawody.profile.store.v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
    }
}
