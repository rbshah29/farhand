package dev.mediaremote.tv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

private const val VARINT = 0
private const val FIXED64 = 1
private const val BYTES = 2
private const val FIXED32 = 5
private const val MAX_FRAME_BYTES = 1 shl 20

class ProtocolException(message: String) : IOException(message)

class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun int(field: Int, value: Int) {
        out.writeVarint((field shl 3 or VARINT).toLong())
        out.writeVarint(value.toLong())
    }

    fun bytes(field: Int, value: ByteArray) {
        out.writeVarint((field shl 3 or BYTES).toLong())
        out.writeVarint(value.size.toLong())
        out.write(value)
    }

    fun string(field: Int, value: String) = bytes(field, value.toByteArray())

    fun message(field: Int, build: ProtoWriter.() -> Unit) = bytes(field, proto(build))

    fun toByteArray(): ByteArray = out.toByteArray()
}

fun proto(build: ProtoWriter.() -> Unit): ByteArray = ProtoWriter().apply(build).toByteArray()

class ProtoMessage(bytes: ByteArray) {
    private val numbers = mutableMapOf<Int, Long>()
    private val blobs = mutableMapOf<Int, MutableList<ByteArray>>()

    init {
        val input = bytes.inputStream()
        while (input.available() > 0) {
            val tag = input.readVarint()
            val field = (tag ushr 3).toInt()
            when (val type = (tag and 7).toInt()) {
                VARINT -> numbers[field] = input.readVarint()
                BYTES -> {
                    val size = input.readVarint()
                    if (size !in 0..input.available()) throw ProtocolException("Truncated field $field")
                    blobs.getOrPut(field) { mutableListOf() } += input.readExactly(size.toInt())
                }
                FIXED64 -> input.readExactly(8)
                FIXED32 -> input.readExactly(4)
                else -> throw ProtocolException("Unknown wire type $type")
            }
        }
    }

    operator fun contains(field: Int): Boolean = field in numbers || field in blobs

    fun int(field: Int): Int = numbers[field]?.toInt() ?: 0

    fun bytes(field: Int): ByteArray? = blobs[field]?.last()

    fun string(field: Int): String = bytes(field)?.decodeToString().orEmpty()

    fun message(field: Int): ProtoMessage? = bytes(field)?.let(::ProtoMessage)
}

fun OutputStream.writeFrame(message: ByteArray) {
    val frame = ByteArrayOutputStream()
    frame.writeVarint(message.size.toLong())
    frame.write(message)
    write(frame.toByteArray())
    flush()
}

fun InputStream.readFrame(): ByteArray {
    val size = readVarint()
    if (size !in 0..MAX_FRAME_BYTES) throw ProtocolException("Unreasonable message size")
    return readExactly(size.toInt())
}

private fun OutputStream.writeVarint(value: Long) {
    var rest = value
    while (rest and 0x7F.inv() != 0L) {
        write((rest and 0x7F or 0x80).toInt())
        rest = rest ushr 7
    }
    write(rest.toInt())
}

private fun InputStream.readVarint(): Long {
    var value = 0L
    for (shift in 0 until 64 step 7) {
        val next = read()
        if (next < 0) throw EOFException()
        value = value or ((next and 0x7F).toLong() shl shift)
        if (next and 0x80 == 0) return value
    }
    throw ProtocolException("Number is too long")
}

private fun InputStream.readExactly(size: Int): ByteArray {
    val bytes = ByteArray(size)
    var filled = 0
    while (filled < size) {
        val count = read(bytes, filled, size - filled)
        if (count < 0) throw EOFException()
        filled += count
    }
    return bytes
}
