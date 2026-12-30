package com.nawody.vpn.hosts

import android.content.Context
import org.json.JSONObject

data class HostEntry(
    val host: String,
    val operator: String,
    val country: String,
    val category: String,
    val score: Int = 0,
    val verifiedAt: Long = 0
)

/** Catalogue embarqué + surcharges mesurées, persistés en JSON. */
class HostRepository(private val context: Context) {

    private val overrides = context.getSharedPreferences("host_scores", Context.MODE_PRIVATE)

    fun load(country: String, operator: String): List<HostEntry> {
        val asset = runCatching {
            context.assets.open("hosts/$country/$operator.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyList()

        val array = JSONObject("{\"h\":$asset}").getJSONArray("h")
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val host = item.optString("host").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            HostEntry(
                host = host,
                operator = operator,
                country = country,
                category = item.optString("category", "inconnu"),
                score = overrides.getInt(key(host), item.optInt("score", 0)),
                verifiedAt = overrides.getLong("t_$host", 0)
            )
        }.sortedWith(compareByDescending<HostEntry> { it.score }.thenByDescending { it.verifiedAt })
    }

    fun record(probe: HostProbe) {
        val previous = overrides.getInt(key(probe.host), 0)
        val next = when {
            probe.ok -> (previous + 10).coerceAtMost(100)
            else -> (previous - 25).coerceAtLeast(0)
        }
        overrides.edit().putInt(key(probe.host), next).putLong("t_${probe.host}", System.currentTimeMillis()).apply()
    }

    fun applyTo(spec: com.nawody.vpn.data.TunnelSpec, host: String) =
        spec.copy(tls = com.nawody.vpn.data.TlsMode.SNI, sniHost = host)

    private fun key(host: String) = "s_$host"
}
