package com.nawody.vpn.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AccountUser(val id: String, val email: String)

object AuthClient {
    private const val BASE_URL = "https://nawody-api-f3me.onrender.com"
    private const val PREFS = "nawody_auth"
    private const val SESSION_KEY = "encrypted_session"
    private const val KEY_ALIAS = "nawody.auth.session.v1"

    fun register(context: Context, email: String, password: String): AccountUser {
        val json = request("POST", "/api/v1/auth/register", JSONObject()
            .put("email", email.trim())
            .put("password", password))
        saveSession(context, json)
        return parseUser(json.getJSONObject("user"))
    }

    fun login(context: Context, email: String, password: String): AccountUser {
        val json = request("POST", "/api/v1/auth/login", JSONObject()
            .put("email", email.trim())
            .put("password", password))
        saveSession(context, json)
        return parseUser(json.getJSONObject("user"))
    }

    fun restoreSession(context: Context): AccountUser? {
        var session = loadSession(context) ?: return null
        var response = requestOrNull("GET", "/api/v1/me", null, session.optString("accessToken"))
        if (response == null) {
            val refresh = session.optString("refreshToken")
            if (refresh.isBlank()) {
                clearSession(context)
                return null
            }
            val renewed = request("POST", "/api/v1/auth/refresh", JSONObject().put("refreshToken", refresh))
            saveSession(context, renewed, session.optJSONObject("user"))
            session = loadSession(context) ?: return null
            response = request("GET", "/api/v1/me", null, session.optString("accessToken"))
        }
        return parseUser(response.getJSONObject("user"))
    }

    fun backupProfiles(context: Context, profiles: List<Profile>, phrase: CharArray) {
        var session = loadSession(context) ?: error("Connecte-toi à ton compte.")
        try {
            ProfileSyncClient.backup(profiles, phrase, session.getString("accessToken"))
        } catch (error: ApiException) {
            if (error.statusCode != 401) throw error
            val renewed = request("POST", "/api/v1/auth/refresh", JSONObject().put("refreshToken", session.getString("refreshToken")))
            saveSession(context, renewed, session.optJSONObject("user"))
            session = loadSession(context) ?: error("Session indisponible.")
            ProfileSyncClient.backup(profiles, phrase, session.getString("accessToken"))
        }
    }

    fun restoreProfiles(context: Context, phrase: CharArray): List<Profile> {
        var session = loadSession(context) ?: error("Connecte-toi à ton compte.")
        try {
            return ProfileSyncClient.restore(phrase, session.getString("accessToken"))
        } catch (error: ApiException) {
            if (error.statusCode != 401) throw error
            val renewed = request("POST", "/api/v1/auth/refresh", JSONObject().put("refreshToken", session.getString("refreshToken")))
            saveSession(context, renewed, session.optJSONObject("user"))
            session = loadSession(context) ?: error("Session indisponible.")
            return ProfileSyncClient.restore(phrase, session.getString("accessToken"))
        }
    }

    fun logout(context: Context) {
        val session = loadSession(context)
        try {
            val refresh = session?.optString("refreshToken").orEmpty()
            if (refresh.isNotBlank()) {
                request("POST", "/api/v1/auth/logout", JSONObject().put("refreshToken", refresh))
            }
        } finally {
            clearSession(context)
        }
    }

    private fun parseUser(json: JSONObject) =
        AccountUser(json.optString("id"), json.optString("email"))

    private fun saveSession(context: Context, response: JSONObject, user: JSONObject? = response.optJSONObject("user")) {
        val session = JSONObject()
            .put("accessToken", response.getString("accessToken"))
            .put("refreshToken", response.getString("refreshToken"))
            .put("user", user)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(session.toString().toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SESSION_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).commit())
    }

    private fun loadSession(context: Context): JSONObject? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SESSION_KEY, null) ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        require(packed.size > 12) { "Session chiffrée invalide" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, packed.copyOfRange(0, 12)))
        return JSONObject(cipher.doFinal(packed.copyOfRange(12, packed.size)).toString(Charsets.UTF_8))
    }

    private fun clearSession(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(SESSION_KEY).commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return generator.generateKey()
    }

    private fun requestOrNull(method: String, path: String, body: JSONObject?, token: String): JSONObject? =
        try { request(method, path, body, token) } catch (error: ApiException) {
            if (error.statusCode == 401) null else throw error
        }

    private fun request(method: String, path: String, body: JSONObject? = null, token: String? = null): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = if (text.isBlank()) JSONObject() else JSONObject(text)
            if (code !in 200..299) {
                throw ApiException(code, json.optString("message").ifBlank { "Erreur serveur (HTTP $code)" })
            }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private class ApiException(val statusCode: Int, message: String) : Exception(message)
}
