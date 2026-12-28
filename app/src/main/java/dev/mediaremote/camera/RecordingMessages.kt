package dev.mediaremote.camera

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

const val RECORDING_LINK_VERSION = 2
const val LINK_WITH_DELETE = 2
const val MOST_READ_BYTES = 256 * 1024

sealed interface RecordingRequest {
    val id: Int

    data class ListAll(override val id: Int) : RecordingRequest

    data class Read(override val id: Int, val recording: Long, val from: Long, val length: Int) : RecordingRequest

    data class Delete(override val id: Int, val recording: Long) : RecordingRequest

    fun encode(): ByteArray = write {
        writeInt(id)
        when (this@RecordingRequest) {
            is ListAll -> writeByte(LIST)
            is Read -> {
                writeByte(READ)
                writeLong(recording)
                writeLong(from)
                writeInt(length)
            }
            is Delete -> {
                writeByte(DELETE)
                writeLong(recording)
            }
        }
    }

    companion object {
        private const val LIST = 0
        private const val READ = 1
        private const val DELETE = 2

        fun decode(message: ByteArray): RecordingRequest? = read(message) {
            val id = readInt()
            when (readByte().toInt()) {
                LIST -> ListAll(id)
                READ -> Read(id, readLong(), readLong(), readInt())
                    .takeIf { it.from >= 0 && it.length in 1..MOST_READ_BYTES }
                DELETE -> Delete(id, readLong())
                else -> null
            }
        }
    }
}

enum class ReplyKind { DATA, END, FAILED }

class RecordingReply(val id: Int, val kind: ReplyKind, val data: ByteArray = ByteArray(0)) {
    fun encode(): ByteArray = write {
        writeInt(id)
        writeByte(kind.ordinal)
        write(data)
    }

    companion object {
        fun decode(message: ByteArray): RecordingReply? = read(message) {
            val id = readInt()
            val kind = ReplyKind.entries.getOrNull(readByte().toInt()) ?: return@read null
            RecordingReply(id, kind, readBytes())
        }
    }
}

fun encodeRecordings(recordings: List<Recording>): ByteArray = write {
    writeInt(recordings.size)
    recordings.forEach {
        writeLong(it.id)
        writeLong(it.bytes)
        writeLong(it.durationMs)
        writeLong(it.startedAtMs)
        writeUTF(it.name)
    }
}

fun decodeRecordings(message: ByteArray): List<Recording>? = read(message) {
    List(readInt()) {
        Recording(
            id = readLong(),
            bytes = readLong(),
            durationMs = readLong(),
            startedAtMs = readLong(),
            name = readUTF(),
        )
    }
}

private fun write(content: DataOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().also { DataOutputStream(it).content() }.toByteArray()

private fun <T> read(message: ByteArray, content: DataInputStream.() -> T?): T? = try {
    DataInputStream(ByteArrayInputStream(message)).content()
} catch (_: IOException) {
    null
}
