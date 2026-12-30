package com.nawody.vpn.data

import org.json.JSONObject
import java.util.UUID

/** Format de fichier natif. `format` sert de garde de version. */
object NawodyFile {

    private const val FORMAT = "nawody/1"

    fun encode(profile: Profile, includeSecrets: Boolean): String {
        val spec = requireNotNull(profile.spec) { "Profil sans paramètres" }
        val specJson = JSONObject()
            .put("serverHost", spec.serverHost)
            .put("serverPort", spec.serverPort)
            .put("tls", spec.tls.name)
            .put("inject", spec.inject.name)
            .put("expectHttpResponse", spec.expectHttpResponse)
            .put("mtu", spec.mtu)
            .put("dnsUpstream", spec.dnsUpstream)
            .put("sshUser", spec.sshUser.orEmpty())
            .put("sniHost", spec.sniHost.orEmpty())
            .put("payload", spec.payload.orEmpty())
            .put("proxyHost", spec.proxyHost.orEmpty())
            .put("proxyPort", spec.proxyPort ?: 0)
            .put("proxyUser", spec.proxyUser.orEmpty())

        if (includeSecrets) {
            specJson.put("sshPassword", spec.sshPassword.orEmpty())
            specJson.put("sshPrivateKey", spec.sshPrivateKey.orEmpty())
            specJson.put("proxyPassword", spec.proxyPassword.orEmpty())
        }

        return JSONObject()
            .put("format", FORMAT)
            .put("id", profile.id)
            .put("name", profile.name)
            .put("operator", profile.operator.orEmpty())
            .put("country", profile.country.orEmpty())
            .put("tags", org.json.JSONArray(profile.tags))
            .put("createdAt", profile.createdAt)
            .put("spec", specJson)
            .toString(2)
    }

    fun decode(text: String): Profile? = runCatching {
        val root = JSONObject(text)
        require(root.optString("format") == FORMAT) { "Format inconnu" }
        val s = root.getJSONObject("spec")
        val spec = TunnelSpec(
            serverHost = s.getString("serverHost"),
            serverPort = s.getInt("serverPort"),
            sshUser = s.optString("sshUser").takeIf { it.isNotEmpty() },
            sshPassword = s.optString("sshPassword").takeIf { it.isNotEmpty() },
            sshPrivateKey = s.optString("sshPrivateKey").takeIf { it.isNotEmpty() },
            tls = TlsMode.valueOf(s.optString("tls", "NONE")),
            sniHost = s.optString("sniHost").takeIf { it.isNotEmpty() },
            inject = InjectMode.valueOf(s.optString("inject", "NORMAL")),
            payload = s.optString("payload").takeIf { it.isNotEmpty() },
            expectHttpResponse = s.optBoolean("expectHttpResponse", false),
            proxyHost = s.optString("proxyHost").takeIf { it.isNotEmpty() },
            proxyPort = s.optInt("proxyPort", 0).takeIf { it > 0 },
            proxyUser = s.optString("proxyUser").takeIf { it.isNotEmpty() },
            proxyPassword = s.optString("proxyPassword").takeIf { it.isNotEmpty() },
            dnsUpstream = s.optString("dnsUpstream", "1.1.1.1"),
            mtu = s.optInt("mtu", TunnelSpec.DEFAULT_MTU)
        ).validate()
        val tags = root.optJSONArray("tags")
        Profile(
            id = root.optString("id").ifEmpty { UUID.randomUUID().toString() },
            name = root.optString("name").ifEmpty { "Profil importé" },
            protocol = "SSH",
            raw = text,
            source = "fichier .nawody",
            spec = spec,
            operator = root.optString("operator").takeIf { it.isNotEmpty() },
            country = root.optString("country").takeIf { it.isNotEmpty() },
            tags = if (tags == null) emptyList() else (0 until tags.length()).map { tags.getString(it) },
            createdAt = root.optLong("createdAt", System.currentTimeMillis())
        )
    }.getOrNull()

    fun deepLink(profile: Profile): String =
        "nawody://p/" + android.util.Base64.encodeToString(
            encode(profile, false).toByteArray(),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
        )

    fun fromDeepLink(link: String): Profile? = runCatching {
        val payload = link.removePrefix("nawody://p/")
        decode(String(android.util.Base64.decode(payload, android.util.Base64.URL_SAFE)))
    }.getOrNull()
}
