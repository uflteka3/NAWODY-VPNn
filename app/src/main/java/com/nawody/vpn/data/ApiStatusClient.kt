package com.nawody.vpn.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ApiStatus(
    val online: Boolean,
    val message: String,
    val apiVersion: Int? = null
)

object ApiStatusClient {
    private const val BASE_URL = "https://nawody-api-f3me.onrender.com"

    fun check(): ApiStatus {
        val health = getJson("/health")
        if (health.optString("status") != "ok") {
            return ApiStatus(false, "Réponse de santé invalide")
        }

        val info = getJson("/api/v1/info")
        val version = info.optInt("apiVersion", -1).takeIf { it > 0 }
        return ApiStatus(
            online = true,
            message = if (version != null) "API en ligne • version $version" else "API en ligne",
            apiVersion = version
        )
    }

    private fun getJson(path: String): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 60_000
            readTimeout = 60_000
            setRequestProperty("Accept", "application/json")
            useCaches = false
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}
