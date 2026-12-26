package app.aeri.mobile.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * One message of the Cast protocol: a small protobuf record, sent with its length in front.
 * Only the text messages the app needs are supported.
 */
data class CastMessage(val source: String, val destination: String, val namespace: String, val text: String) {
    fun toFrame(): ByteArray {
        val body = ByteArrayOutputStream()
        fun varint(value: Int) {
            var rest = value
            while (rest and 0x7F.inv() != 0) {
                body.write(rest and 0x7F or 0x80)
                rest = rest ushr 7
            }
            body.write(rest)
        }
        fun number(field: Int, value: Int) { varint(field shl 3); varint(value) }
        fun string(field: Int, value: String) {
            val bytes = value.toByteArray()
            varint(field shl 3 or 2)
            varint(bytes.size)
            body.write(bytes)
        }
        number(1, 0) // Protocol version 2.1.0
        string(2, source)
        string(3, destination)
        string(4, namespace)
        number(5, 0) // The payload is text
        string(6, text)
        val size = body.size()
        return byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()) + body.toByteArray()
    }

    companion object {
        const val MAX_SIZE = 1 shl 20

        /** Waits for the next message. Throws when the connection ends or makes no sense. */
        fun read(input: InputStream): CastMessage {
            val data = DataInputStream(input)
            val size = data.readInt()
            if (size !in 0..MAX_SIZE) throw IOException("Bad message size $size")
            return parse(ByteArray(size).also(data::readFully))
        }

        fun parse(body: ByteArray): CastMessage {
            var at = 0
            fun varint(): Long {
                var value = 0L
                var shift = 0
                while (true) {
                    if (at >= body.size || shift > 63) throw EOFException()
                    val b = body[at++].toInt()
                    value = value or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return value
                    shift += 7
                }
            }
            fun skip(count: Long): Int {
                if (count < 0 || count > body.size - at) throw EOFException()
                return at.also { at += count.toInt() }
            }
            val texts = HashMap<Int, String>()
            while (at < body.size) {
                val key = varint()
                when ((key and 7).toInt()) {
                    0 -> varint()
                    1 -> skip(8)
                    2 -> { val n = varint(); val from = skip(n); texts[(key ushr 3).toInt()] = String(body, from, n.toInt()) }
                    5 -> skip(4)
                    else -> throw IOException("Unknown field type")
                }
            }
            return CastMessage(texts[2].orEmpty(), texts[3].orEmpty(), texts[4].orEmpty(), texts[6].orEmpty())
        }
    }
}
