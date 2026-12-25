package com.mediumdev.tvremote.atv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** The few parts of protobuf's wire format that the TV protocol uses. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun int(field: Int, value: Int) = apply { tag(field, 0); varint(value.toLong()) }
    fun bool(field: Int, value: Boolean) = int(field, if (value) 1 else 0)
    fun string(field: Int, value: String) = bytes(field, value.toByteArray())
    fun bytes(field: Int, value: ByteArray) = apply {
        tag(field, 2)
        varint(value.size.toLong())
        out.write(value, 0, value.size)
    }
    fun message(field: Int, build: ProtoWriter.() -> Unit) = bytes(field, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()

    /** The message with its length in front, as it goes over the socket. */
    fun framed(): ByteArray {
        val body = toByteArray()
        return ProtoWriter().apply { varint(body.size.toLong()); out.write(body, 0, body.size) }.toByteArray()
    }

    private fun tag(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())

    private fun varint(value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) {
            out.write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }
}

/** A read message: fields by number. Unknown fields are kept and ignored. */
class ProtoMessage private constructor(private val fields: Map<Int, List<Any>>) {
    operator fun contains(field: Int) = field in fields
    fun int(field: Int, default: Int = 0) = (fields[field]?.lastOrNull() as? Long)?.toInt() ?: default
    fun bool(field: Int) = int(field) != 0
    fun bytes(field: Int) = fields[field]?.lastOrNull() as? ByteArray
    fun string(field: Int) = bytes(field)?.toString(Charsets.UTF_8) ?: ""
    fun message(field: Int): ProtoMessage? = bytes(field)?.let { runCatching { parse(it) }.getOrNull() }
    fun messages(field: Int) = fields[field].orEmpty().filterIsInstance<ByteArray>().mapNotNull { runCatching { parse(it) }.getOrNull() }

    companion object {
        private const val MAX_MESSAGE = 4 * 1024 * 1024

        fun parse(data: ByteArray): ProtoMessage {
            val fields = HashMap<Int, MutableList<Any>>()
            var at = 0
            fun varint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    if (at >= data.size || shift > 63) throw IOException("Bad varint")
                    val b = data[at++].toInt()
                    result = result or ((b and 0x7f).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                }
            }
            while (at < data.size) {
                val tag = varint().toInt()
                val value: Any = when (tag and 7) {
                    0 -> varint()
                    1 -> { at += 8; 0L }
                    2 -> {
                        val size = varint()
                        if (size < 0 || size > data.size - at) throw IOException("Bad length")
                        data.copyOfRange(at, at + size.toInt()).also { at += size.toInt() }
                    }
                    5 -> { at += 4; 0L }
                    else -> throw IOException("Unknown wire type")
                }
                fields.getOrPut(tag ushr 3) { ArrayList(1) }.add(value)
            }
            return ProtoMessage(fields)
        }

        /** Reads one framed message, waiting for it. */
        fun read(input: InputStream): ProtoMessage {
            var size = 0
            var shift = 0
            while (true) {
                val b = input.read()
                if (b < 0) throw EOFException()
                size = size or ((b and 0x7f) shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift > 28) throw IOException("Bad frame")
            }
            if (size < 0 || size > MAX_MESSAGE) throw IOException("Bad frame")
            val data = ByteArray(size)
            var got = 0
            while (got < size) {
                val n = input.read(data, got, size - got)
                if (n < 0) throw EOFException()
                got += n
            }
            return parse(data)
        }
    }
}
