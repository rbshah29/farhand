package dev.mediaremote.camera

import android.media.MediaDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.IOException

class RemoteVideo(
    private val bytes: Long,
    private val read: suspend (from: Long, length: Int) -> ByteArray,
) : MediaDataSource() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val blocks = LinkedHashMap<Long, Deferred<ByteArray>>(16, 0.75f, true)

    override fun getSize(): Long = bytes

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position !in 0 until bytes) return -1
        val wanted = minOf(size.toLong(), bytes - position).toInt()
        var copied = 0
        while (copied < wanted) {
            val at = position + copied
            val block = load(at / BLOCK_BYTES)
            val start = (at % BLOCK_BYTES).toInt()
            val count = minOf(wanted - copied, block.size - start)
            block.copyInto(buffer, offset + copied, start, start + count)
            copied += count
        }
        return copied
    }

    override fun close() = scope.cancel()

    private fun load(index: Long): ByteArray {
        val block = block(index)
        for (next in index + 1..index + AHEAD) if (next * BLOCK_BYTES < bytes) block(next)
        while (blocks.size > MOST_BLOCKS) blocks.remove(blocks.keys.first())
        return try {
            runBlocking { block.await() }
        } catch (e: IOException) {
            blocks.remove(index)
            throw e
        } catch (e: CancellationException) {
            throw IOException("Closed", e)
        }
    }

    private fun block(index: Long): Deferred<ByteArray> {
        blocks[index]?.let { if (!it.isCancelled) return it }
        val from = index * BLOCK_BYTES
        return scope.async { read(from, minOf(BLOCK_BYTES.toLong(), bytes - from).toInt()) }.also { blocks[index] = it }
    }

    private companion object {
        const val BLOCK_BYTES = 128 * 1024
        const val AHEAD = 4
        const val MOST_BLOCKS = 32
    }
}
