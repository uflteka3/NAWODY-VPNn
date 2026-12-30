package com.nawody.vpn.data

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** XXTEA (déchiffrement) — couche du conteneur .ehi. */
object Xxtea {

    private const val DELTA = 0x9E3779B9L

    fun decrypt(data: ByteArray, key: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val padded = data.copyOf(((data.size + 3) / 4) * 4)
        val keyBuffer = ByteBuffer.wrap(key.copyOf(16)).order(ByteOrder.LITTLE_ENDIAN)
        val k = LongArray(4) { keyBuffer.int.toLong() and 0xFFFFFFFFL }
        val n = padded.size / 4
        val buffer = ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN)
        val v = LongArray(n) { buffer.int.toLong() and 0xFFFFFFFFL }

        var y = v[0]
        var rounds = ((6 + 52 / n) * DELTA) and 0xFFFFFFFFL
        while (rounds != 0L) {
            val e = (rounds ushr 2) and 3
            var p = n - 1
            while (p > 0) {
                val z = v[p - 1]
                val mx = (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor
                    ((rounds xor y) + (k[(p and 3) xor e.toInt()] xor z))
                y = v[p]
                v[p] = (v[p] - mx) and 0xFFFFFFFFL
                p--
            }
            val z = v[n - 1]
            val mx = (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor
                ((rounds xor y) + (k[e.toInt()] xor z))
            y = v[0]
            v[0] = (v[0] - mx) and 0xFFFFFFFFL
            rounds = (rounds - DELTA) and 0xFFFFFFFFL
        }

        val out = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { out.putInt(it.toInt()) }
        val plain = out.array()
        val length = v.last().toInt()
        return if (length in 1..plain.size) plain.copyOf(length) else plain.trimEnd(0)
    }

    private fun ByteArray.trimEnd(value: Byte): ByteArray {
        var end = size
        while (end > 0 && this[end - 1] == value) end--
        return copyOf(end)
    }
}
