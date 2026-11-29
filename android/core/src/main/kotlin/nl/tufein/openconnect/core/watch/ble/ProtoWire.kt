// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.io.ByteArrayOutputStream

/**
 * The little of Protocol Buffers' wire format the watch's web questions need (v1.51.0): varints and length-delimited
 * fields, no generated code. A message is a list of fields; each has a number and a wire type (0 a number, 2 a block of
 * bytes; 1 and 5 are fixed-size numbers that are skipped). [ProtoReader.next] gives null at the end and also at the first
 * thing that does not fit, so a half-understood message ends the reading instead of throwing.
 */
internal class ProtoReader(private val bytes: ByteArray) {
    private var pos = 0

    /** One field: [number] and [wireType], with the number in [value] (wire type 0) or the bytes in [data] (wire type 2). */
    class Field(val number: Int, val wireType: Int, val value: Long, val data: ByteArray?) {
        fun text(): String? = data?.toString(Charsets.UTF_8)
    }

    private fun varint(): Long? {
        var result = 0L
        var shift = 0
        while (pos < bytes.size && shift < 64) {
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        return null
    }

    fun next(): Field? {
        while (pos < bytes.size) {
            val tag = varint() ?: return null
            val number = (tag ushr 3).toInt()
            when (val wire = (tag and 7).toInt()) {
                0 -> return Field(number, wire, varint() ?: return null, null)
                2 -> {
                    val length = varint() ?: return null
                    if (length < 0 || length > bytes.size - pos) return null
                    val data = bytes.copyOfRange(pos, pos + length.toInt())
                    pos += length.toInt()
                    return Field(number, wire, 0, data)
                }
                1 -> if (pos + 8 <= bytes.size) pos += 8 else return null
                5 -> if (pos + 4 <= bytes.size) pos += 4 else return null
                else -> return null
            }
        }
        return null
    }

    /** All fields, in order. */
    fun all(): List<Field> {
        val out = ArrayList<Field>()
        while (true) out += next() ?: return out
    }

    companion object {
        /** The first field with [number] in [bytes], or null. */
        fun find(bytes: ByteArray, number: Int): Field? = ProtoReader(bytes).all().firstOrNull { it.number == number }
    }
}

internal object ProtoWriter {
    fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (v and 0x7FL.inv() != 0L) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
        return out.toByteArray()
    }

    /** Field [number] holding a block of bytes (a message, a string or raw bytes). */
    fun bytes(number: Int, data: ByteArray): ByteArray = varint((number.toLong() shl 3) or 2) + varint(data.size.toLong()) + data

    fun string(number: Int, text: String): ByteArray = bytes(number, text.toByteArray(Charsets.UTF_8))

    /** Field [number] holding a whole number. */
    fun number(number: Int, value: Long): ByteArray = varint(number.toLong() shl 3) + varint(value)
}
