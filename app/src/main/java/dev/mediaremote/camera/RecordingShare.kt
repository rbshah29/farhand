package dev.mediaremote.camera

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

class RecordingShare(private val context: Context) {
    private val recordings = Recordings(context)

    suspend fun serve(wire: Wire) = withContext(Dispatchers.IO) {
        val files = LinkedHashMap<Long, FileInputStream>()
        try {
            for (message in wire.incoming) {
                val request = RecordingRequest.decode(message) ?: continue
                val data = try {
                    when (request) {
                        is RecordingRequest.ListAll -> encodeRecordings(recordings.list().filter { it.bytes > 0 })
                        is RecordingRequest.Read -> read(files, request)
                        is RecordingRequest.Delete -> {
                            files.remove(request.recording)?.close()
                            delete(request.recording)
                        }
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "Could not read a recording", e)
                    files.remove((request as? RecordingRequest.Read)?.recording)?.close()
                    null
                }
                reply(wire, request.id, data)
            }
        } finally {
            files.values.forEach { it.close() }
        }
    }

    private suspend fun reply(wire: Wire, id: Int, data: ByteArray?) {
        if (data == null) return wire.send(RecordingReply(id, ReplyKind.FAILED).encode())
        for (start in data.indices step CHUNK_BYTES) {
            val chunk = data.copyOfRange(start, minOf(start + CHUNK_BYTES, data.size))
            wire.send(RecordingReply(id, ReplyKind.DATA, chunk).encode())
        }
        wire.send(RecordingReply(id, ReplyKind.END).encode())
    }

    private fun read(files: LinkedHashMap<Long, FileInputStream>, request: RecordingRequest.Read): ByteArray {
        val file = files[request.recording] ?: open(request.recording).also {
            if (files.size >= MOST_OPEN) files.remove(files.keys.first())?.close()
            files[request.recording] = it
        }
        val buffer = ByteBuffer.allocate(request.length)
        while (buffer.hasRemaining()) {
            if (file.channel.read(buffer, request.from + buffer.position()) < 0) break
        }
        return buffer.array().copyOf(buffer.position())
    }

    private fun delete(id: Long): ByteArray {
        recordings.list().firstOrNull { it.id == id }?.let { recordings.delete(it.uri) }
        if (recordings.list().any { it.id == id }) throw IOException("The recording was not deleted")
        return ByteArray(0)
    }

    private fun open(id: Long): FileInputStream {
        val recording = recordings.list().firstOrNull { it.id == id } ?: throw IOException("No such recording")
        val file = try {
            context.contentResolver.openFileDescriptor(recording.uri, "r")
        } catch (e: SecurityException) {
            throw IOException("The recording was just deleted", e)
        } ?: throw IOException("No file")
        return ParcelFileDescriptor.AutoCloseInputStream(file)
    }

    private companion object {
        const val TAG = "RecordingShare"
        const val CHUNK_BYTES = 16 * 1024
        const val MOST_OPEN = 4
    }
}
