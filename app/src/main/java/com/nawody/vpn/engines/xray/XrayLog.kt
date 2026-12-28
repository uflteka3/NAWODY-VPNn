package com.nawody.vpn.engines.xray

import android.content.Context
import java.io.File
import java.io.RandomAccessFile

/** Journal du moteur Xray, gardé dans le cache privé de l'application. */
object XrayLog {
    fun file(context: Context) = File(context.cacheDir, "xray.log")

    fun tail(context: Context, lines: Int = 150): List<String> = runCatching {
        val file = file(context)
        if (!file.exists()) return emptyList()
        RandomAccessFile(file, "r").use { input ->
            val start = maxOf(0L, input.length() - 64 * 1024)
            input.seek(start)
            val bytes = ByteArray((input.length() - start).toInt())
            input.readFully(bytes)
            String(bytes, Charsets.UTF_8).lines().filter { it.isNotBlank() }.takeLast(lines)
        }
    }.getOrDefault(emptyList())
}
