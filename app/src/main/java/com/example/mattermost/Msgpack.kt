package com.example.mattermost

import java.io.ByteArrayOutputStream

/**
 * The little of MessagePack that Calls uses: the websocket's binary messages, which the server reads as MessagePack,
 * and the messages on the media connection's data channel, a number that says what it is and then its payload.
 */
internal object Msgpack {
    /** Encodes strings, whole numbers, booleans, null, byte arrays, maps of strings and lists. */
    fun encode(value: Any?): ByteArray = ByteArrayOutputStream().also { write(it, value) }.toByteArray()

    private fun write(out: ByteArrayOutputStream, value: Any?) {
        when (value) {
            null -> out.write(0xc0)
            is Boolean -> out.write(if (value) 0xc3 else 0xc2)
            is Int -> integer(out, value.toLong())
            is Long -> integer(out, value)
            is Double -> {
                out.write(0xcb)
                val bits = java.lang.Double.doubleToLongBits(value)
                for (shift in 56 downTo 0 step 8) out.write((bits shr shift).toInt() and 0xff)
            }
            is String -> {
                val bytes = value.toByteArray(Charsets.UTF_8)
                when {
                    bytes.size < 32 -> out.write(0xa0 or bytes.size)
                    bytes.size < 256 -> { out.write(0xd9); out.write(bytes.size) }
                    bytes.size < 65536 -> { out.write(0xda); big(out, bytes.size.toLong(), 2) }
                    else -> { out.write(0xdb); big(out, bytes.size.toLong(), 4) }
                }
                out.write(bytes)
            }
            is ByteArray -> {
                when {
                    value.size < 256 -> { out.write(0xc4); out.write(value.size) }
                    value.size < 65536 -> { out.write(0xc5); big(out, value.size.toLong(), 2) }
                    else -> { out.write(0xc6); big(out, value.size.toLong(), 4) }
                }
                out.write(value)
            }
            is Map<*, *> -> {
                header(out, value.size, 0x80, 0xde)
                for ((key, item) in value) {
                    write(out, key)
                    write(out, item)
                }
            }
            is List<*> -> {
                header(out, value.size, 0x90, 0xdc)
                value.forEach { write(out, it) }
            }
            else -> throw IllegalArgumentException("Can't encode ${value::class.simpleName}")
        }
    }

    private fun header(out: ByteArrayOutputStream, size: Int, small: Int, large: Int) {
        if (size < 16) out.write(small or size) else {
            out.write(large)
            big(out, size.toLong(), 2)
        }
    }

    private fun integer(out: ByteArrayOutputStream, value: Long) {
        when {
            value in 0..127 -> out.write(value.toInt())
            value in -32..-1 -> out.write(value.toInt() and 0xff)
            value in 0..0xff -> { out.write(0xcc); out.write(value.toInt()) }
            value in 0..0xffff -> { out.write(0xcd); big(out, value, 2) }
            value in 0..0xffffffffL -> { out.write(0xce); big(out, value, 4) }
            value >= 0 -> { out.write(0xcf); big(out, value, 8) }
            else -> { out.write(0xd3); big(out, value, 8) }
        }
    }

    private fun big(out: ByteArrayOutputStream, value: Long, bytes: Int) {
        for (shift in (bytes - 1) * 8 downTo 0 step 8) out.write((value shr shift).toInt() and 0xff)
    }

    /** All the values one after the other in [data], such as a data channel message's number and payload. */
    fun decodeAll(data: ByteArray): List<Any?> {
        val reader = Reader(data)
        val values = mutableListOf<Any?>()
        while (reader.more()) values += reader.read()
        return values
    }

    private class Reader(val data: ByteArray) {
        var at = 0
        fun more() = at < data.size

        private fun byte() = data[at++].toInt() and 0xff

        private fun unsigned(bytes: Int): Long {
            var value = 0L
            repeat(bytes) { value = (value shl 8) or byte().toLong() }
            return value
        }

        private fun signed(bytes: Int): Long {
            val value = unsigned(bytes)
            val shift = 64 - bytes * 8
            return (value shl shift) shr shift
        }

        private fun bytes(size: Int): ByteArray = data.copyOfRange(at, at + size).also { at += size }

        fun read(): Any? {
            val tag = byte()
            return when {
                tag <= 0x7f -> tag.toLong()
                tag in 0x80..0x8f -> map(tag and 0x0f)
                tag in 0x90..0x9f -> list(tag and 0x0f)
                tag in 0xa0..0xbf -> String(bytes(tag and 0x1f), Charsets.UTF_8)
                tag >= 0xe0 -> (tag - 256).toLong()
                else -> when (tag) {
                    0xc0 -> null
                    0xc2 -> false
                    0xc3 -> true
                    0xc4 -> bytes(unsigned(1).toInt())
                    0xc5 -> bytes(unsigned(2).toInt())
                    0xc6 -> bytes(unsigned(4).toInt())
                    0xca -> java.lang.Float.intBitsToFloat(unsigned(4).toInt()).toDouble()
                    0xcb -> java.lang.Double.longBitsToDouble(unsigned(8))
                    0xcc -> unsigned(1)
                    0xcd -> unsigned(2)
                    0xce -> unsigned(4)
                    0xcf -> unsigned(8)
                    0xd0 -> signed(1)
                    0xd1 -> signed(2)
                    0xd2 -> signed(4)
                    0xd3 -> signed(8)
                    0xd9 -> String(bytes(unsigned(1).toInt()), Charsets.UTF_8)
                    0xda -> String(bytes(unsigned(2).toInt()), Charsets.UTF_8)
                    0xdb -> String(bytes(unsigned(4).toInt()), Charsets.UTF_8)
                    0xdc -> list(unsigned(2).toInt())
                    0xde -> map(unsigned(2).toInt())
                    else -> throw IllegalArgumentException("Unsupported MessagePack type 0x${tag.toString(16)}")
                }
            }
        }

        private fun list(size: Int): List<Any?> = List(size) { read() }
        private fun map(size: Int): Map<Any?, Any?> = buildMap { repeat(size) { put(read(), read()) } }
    }
}
