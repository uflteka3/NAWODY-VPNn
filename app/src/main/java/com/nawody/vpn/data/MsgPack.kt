package com.nawody.vpn.data

/** Lecteur MessagePack minimal, suffisant pour les enveloppes DarkTunnel. */
object MsgPack {

    fun decode(bytes: ByteArray): Any? = Reader(bytes).read(0)

    private class Reader(private val data: ByteArray) {
        private var position = 0

        fun read(depth: Int): Any? {
            require(depth <= 40) { "MessagePack trop profond" }
            require(position < data.size) { "MessagePack tronqué" }
            val type = data[position++].toInt() and 0xFF
            return when {
                type <= 0x7F -> type.toLong()
                type >= 0xE0 -> (type - 0x100).toLong()
                type in 0x80..0x8F -> map(type and 0x0F, depth)
                type in 0x90..0x9F -> list(type and 0x0F, depth)
                type in 0xA0..0xBF -> text(type and 0x1F)
                else -> when (type) {
                    0xC0 -> null
                    0xC2 -> false
                    0xC3 -> true
                    0xC4 -> binary(u8())
                    0xC5 -> binary(u16())
                    0xC6 -> binary(u32())
                    0xCA -> Float.fromBits(int32()).toDouble()
                    0xCB -> Double.fromBits(int64())
                    0xCC -> u8().toLong()
                    0xCD -> u16().toLong()
                    0xCE -> u32().toLong()
                    0xCF -> int64()
                    0xD0 -> data[position++].toLong()
                    0xD1 -> int16().toLong()
                    0xD2 -> int32().toLong()
                    0xD3 -> int64()
                    0xD9 -> text(u8())
                    0xDA -> text(u16())
                    0xDB -> text(u32())
                    0xDC -> list(u16(), depth)
                    0xDD -> list(u32(), depth)
                    0xDE -> map(u16(), depth)
                    0xDF -> map(u32(), depth)
                    else -> throw IllegalArgumentException("Type MessagePack non géré : $type")
                }
            }
        }

        private fun list(size: Int, depth: Int): List<Any?> {
            require(size <= 1_000_000) { "Tableau MessagePack démesuré" }
            return (0 until size).map { read(depth + 1) }
        }

        private fun map(size: Int, depth: Int): Map<String, Any?> {
            require(size <= 1_000_000) { "Map MessagePack démesurée" }
            val out = LinkedHashMap<String, Any?>(size)
            repeat(size) {
                val key = read(depth + 1)
                out[key?.toString() ?: ""] = read(depth + 1)
            }
            return out
        }

        private fun take(size: Int): ByteArray {
            require(size >= 0 && position + size <= data.size) { "Dépassement MessagePack" }
            return data.copyOfRange(position, position + size).also { position += size }
        }

        private fun binary(size: Int) = take(size)
        private fun text(size: Int) = String(take(size), Charsets.UTF_8)

        private fun u8(): Int = take(1)[0].toInt() and 0xFF
        private fun u16(): Int = (u8() shl 8) or u8()
        private fun u32(): Int {
            val value = int32()
            require(value >= 0) { "Taille MessagePack négative" }
            return value
        }
        private fun int16(): Short = u16().toShort()
        private fun int32(): Int = (u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8()
        private fun int64(): Long {
            var value = 0L
            repeat(8) { value = (value shl 8) or u8().toLong() }
            return value
        }
    }
}
