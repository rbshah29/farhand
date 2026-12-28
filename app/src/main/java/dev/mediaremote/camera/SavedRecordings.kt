package dev.mediaremote.camera

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore.Downloads
import android.provider.MediaStore.MediaColumns
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException

class NoRoomException : IOException("Not enough storage")

class SavedRecordings(context: Context) {
    private val resolver = context.contentResolver
    private val owner = context.packageName

    suspend fun list(): Set<Pair<String, Long>> = withContext(Dispatchers.IO) {
        val found = mutableSetOf<Pair<String, Long>>()
        resolver.query(
            Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.SIZE),
            "${MediaColumns.RELATIVE_PATH} = ? AND ${MediaColumns.OWNER_PACKAGE_NAME} = ?",
            arrayOf("${Environment.DIRECTORY_DOWNLOADS}/", owner),
            null,
        )?.use { rows -> while (rows.moveToNext()) found += rows.getString(0) to rows.getLong(1) }
        found
    }

    suspend fun save(
        recording: Recording,
        read: suspend (from: Long, length: Int) -> ByteArray,
        onWritten: (Long) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        if (free < recording.bytes + SPARE_BYTES) throw NoRoomException()
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, recording.name)
            put(MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Could not make a file")
        var saved = false
        try {
            write(uri, recording.bytes, read, onWritten)
            resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
            saved = true
        } finally {
            if (!saved) resolver.delete(uri, null, null)
        }
        uri
    }

    private suspend fun write(
        uri: Uri,
        bytes: Long,
        read: suspend (from: Long, length: Int) -> ByteArray,
        onWritten: (Long) -> Unit,
    ) = coroutineScope {
        (resolver.openOutputStream(uri) ?: throw IOException("Could not open the file")).use { file ->
            val coming = ArrayDeque<Deferred<ByteArray>>()
            var asked = 0L
            var written = 0L
            while (written < bytes) {
                while (asked < bytes && coming.size < AT_ONCE) {
                    val from = asked
                    val length = minOf(BLOCK_BYTES.toLong(), bytes - from).toInt()
                    coming += async { read(from, length) }
                    asked += length
                }
                val block = coming.removeFirst().await()
                file.write(block)
                written += block.size
                onWritten(written)
            }
        }
    }

    private companion object {
        const val SPARE_BYTES = 500_000_000L
        const val BLOCK_BYTES = 128 * 1024
        const val AT_ONCE = 6
    }
}
