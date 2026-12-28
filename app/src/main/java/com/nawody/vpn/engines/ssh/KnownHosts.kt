package com.nawody.vpn.engines.ssh

import android.content.Context
import android.util.Base64
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo

/** Retient la clé du serveur à la première connexion et refuse tout changement ensuite. */
class KnownHosts(context: Context) : HostKeyRepository {
    private val preferences = context.getSharedPreferences("nawody_known_hosts", Context.MODE_PRIVATE)

    override fun check(host: String, key: ByteArray): Int {
        val encoded = Base64.encodeToString(key, Base64.NO_WRAP)
        // Le type de clé fait partie des octets : on le garde dans le nom pour ne comparer que des clés de même type.
        val size = ((key[0].toInt() and 0xff) shl 24) or ((key[1].toInt() and 0xff) shl 16) or
            ((key[2].toInt() and 0xff) shl 8) or (key[3].toInt() and 0xff)
        val entry = "$host ${String(key, 4, size, Charsets.US_ASCII)}"
        val saved = preferences.getString(entry, null)
        return when (saved) {
            null -> {
                preferences.edit().putString(entry, encoded).apply()
                HostKeyRepository.OK
            }
            encoded -> HostKeyRepository.OK
            else -> HostKeyRepository.CHANGED
        }
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID(): String = "nawody"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}
