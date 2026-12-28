package dev.mediaremote.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class RecordingGoneException : IOException("The recording is no longer there")

class RecordingLink(private val wire: Wire) {
    private class Pending {
        val data = ByteArrayOutputStream()
        val done = CompletableDeferred<ByteArray>()
    }

    private val ids = AtomicInteger()
    private val pending = ConcurrentHashMap<Int, Pending>()
    @Volatile private var closed = false

    suspend fun receive() {
        try {
            for (message in wire.incoming) {
                val reply = RecordingReply.decode(message) ?: continue
                val waiting = pending[reply.id] ?: continue
                when (reply.kind) {
                    ReplyKind.DATA -> waiting.data.write(reply.data)
                    ReplyKind.END -> waiting.done.complete(waiting.data.toByteArray())
                    ReplyKind.FAILED -> waiting.done.completeExceptionally(RecordingGoneException())
                }
            }
        } finally {
            closed = true
            pending.values.forEach { it.done.completeExceptionally(IOException("Connection lost")) }
        }
    }

    suspend fun list(): List<Recording> =
        decodeRecordings(ask { RecordingRequest.ListAll(it) }) ?: throw IOException("Unreadable list")

    suspend fun read(recording: Long, from: Long, length: Int): ByteArray {
        val data = ask { RecordingRequest.Read(it, recording, from, length) }
        if (data.size != length) throw RecordingGoneException()
        return data
    }

    suspend fun delete(recording: Long) {
        ask { RecordingRequest.Delete(it, recording) }
    }

    private suspend fun ask(request: (Int) -> RecordingRequest): ByteArray {
        val id = ids.incrementAndGet()
        val waiting = Pending()
        pending[id] = waiting
        try {
            if (closed) throw IOException("Connection lost")
            wire.send(request(id).encode())
            return withTimeoutOrNull(REPLY_MS) { waiting.done.await() } ?: throw IOException("No reply")
        } finally {
            pending.remove(id)
        }
    }

    private companion object {
        const val REPLY_MS = 30_000L
    }
}
