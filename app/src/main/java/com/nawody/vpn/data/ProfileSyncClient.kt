package com.nawody.vpn.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * One encrypted bundle per account. The recovery phrase never leaves the device.
 * Server receives only an AES-256-GCM envelope.
 */
object ProfileSyncClient {
    private const val BASE_URL = "https://nawody-api-f3me.onrender.com"
    private const val BUNDLE_ID = "00000000-0000-4000-8000-000000000001"
    private const val ITERATIONS = 310_000

    fun backup(profiles: List<Profile>, recoveryPhrase: CharArray, accessToken: String) {
        require(recoveryPhrase.size >= 16) { "La phrase de récupération doit contenir au moins 16 caractères." }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val key = deriveKey(recoveryPhrase, salt)
        val plain = JSONArray().apply {
            profiles.forEach { p ->
                put(JSONObject().put("id",p.id).put("name",p.name).put("protocol",p.protocol)
                    .put("rawConfig",p.rawConfig).put("source",p.source))
            }
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key,"AES"), GCMParameterSpec(128,nonce))
        val encrypted = cipher.doFinal(plain)
        val envelope = JSONObject()
            .put("version",1).put("algorithm","AES-256-GCM")
            .put("nonce",Base64.encodeToString(nonce,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
            .put("ciphertext",Base64.encodeToString(encrypted,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
            .put("kdf","PBKDF2-HMAC-SHA256").put("iterations",ITERATIONS)
            .put("salt",Base64.encodeToString(salt,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
        request("PUT","/api/v1/profiles/$BUNDLE_ID",JSONObject().put("encryptedProfile",envelope),accessToken)
    }

    fun restore(recoveryPhrase: CharArray, accessToken: String): List<Profile> {
        require(recoveryPhrase.size >= 16) { "La phrase de récupération doit contenir au moins 16 caractères." }
        val response = request("GET","/api/v1/profiles",null,accessToken)
        val rows = response.optJSONArray("profiles") ?: JSONArray()
        val envelope = (0 until rows.length()).map { rows.getJSONObject(it) }
            .firstOrNull { it.optString("id") == BUNDLE_ID }
            ?.optJSONObject("encryptedProfile") ?: error("Aucune sauvegarde trouvée pour ce compte.")
        require(envelope.optInt("version") == 1 && envelope.optString("algorithm") == "AES-256-GCM") { "Format de sauvegarde inconnu." }
        require(envelope.optString("kdf") == "PBKDF2-HMAC-SHA256" && envelope.optInt("iterations") == ITERATIONS) { "Paramètres de dérivation invalides." }
        val salt = decode(envelope.getString("salt"))
        val nonce = decode(envelope.getString("nonce"))
        val encrypted = decode(envelope.getString("ciphertext"))
        require(salt.size == 16 && nonce.size == 12 && encrypted.size >= 16) { "Sauvegarde chiffrée invalide." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(deriveKey(recoveryPhrase,salt),"AES"),GCMParameterSpec(128,nonce))
        val array = JSONArray(cipher.doFinal(encrypted).toString(Charsets.UTF_8))
        return buildList {
            for(i in 0 until array.length()) {
                val p=array.getJSONObject(i)
                add(Profile(p.getString("id"),p.getString("name"),p.getString("protocol"),p.getString("rawConfig"),p.getString("source")))
            }
        }
    }

    private fun deriveKey(phrase: CharArray,salt: ByteArray): ByteArray {
        val spec=PBEKeySpec(phrase,salt,ITERATIONS,256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    private fun decode(value:String)=Base64.decode(value,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun request(method:String,path:String,body:JSONObject?,token:String):JSONObject {
        val c=(URL(BASE_URL+path).openConnection() as HttpURLConnection).apply {
            requestMethod=method; connectTimeout=20000; readTimeout=20000
            setRequestProperty("Accept","application/json")
            setRequestProperty("Authorization","Bearer $token")
            if(body!=null){doOutput=true;setRequestProperty("Content-Type","application/json; charset=utf-8")}
        }
        try {
            if(body!=null)c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
            val code=c.responseCode
            val stream=if(code in 200..299)c.inputStream else c.errorStream
            val text=stream?.bufferedReader(Charsets.UTF_8)?.use{it.readText()}.orEmpty()
            val json=if(text.isBlank())JSONObject() else JSONObject(text)
            if(code !in 200..299) error(json.optString("message").ifBlank{"Erreur de synchronisation HTTP $code"})
            return json
        } finally { c.disconnect() }
    }
}
