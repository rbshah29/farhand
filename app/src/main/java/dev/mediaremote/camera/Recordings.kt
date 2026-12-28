package dev.mediaremote.camera

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore.MediaColumns
import android.provider.MediaStore.Video
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Recording(
    val id: Long,
    val bytes: Long,
    val name: String = "",
    val durationMs: Long = 0,
    val startedAtMs: Long = 0,
) {
    val uri: Uri get() = ContentUris.withAppendedId(Video.Media.EXTERNAL_CONTENT_URI, id)
}

fun recordingsToDelete(newestFirst: List<Recording>, freeBytes: Long): List<Recording> {
    var kept = 0L
    var free = freeBytes
    val overCap = newestFirst.filter {
        kept += it.bytes
        kept > Recordings.MAX_TOTAL_BYTES
    }
    free += overCap.sumOf { it.bytes }
    val forSpace = (newestFirst - overCap.toSet()).asReversed().takeWhile {
        (free < Recordings.MIN_FREE_BYTES).also { needed -> if (needed) free += it.bytes }
    }
    return overCap + forSpace
}

class Recordings(context: Context) {
    private val resolver = context.contentResolver
    private val owner = context.packageName

    fun create(): Uri? {
        val name = "Farhand " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, name)
            put(MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaColumns.IS_PENDING, 1)
        }
        return resolver.insert(Video.Media.EXTERNAL_CONTENT_URI, values)
    }

    fun finish(uri: Uri) {
        resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
    }

    fun delete(uri: Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: SecurityException) {
            Log.w("Recordings", "Already deleted", e)
        }
    }

    fun makeRoom(): Boolean {
        recordingsToDelete(list(), freeBytes()).forEach { delete(it.uri) }
        return freeBytes() >= MIN_FREE_BYTES
    }

    fun list(): List<Recording> {
        val found = mutableListOf<Recording>()
        resolver.query(
            Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaColumns._ID,
                MediaColumns.SIZE,
                MediaColumns.DISPLAY_NAME,
                MediaColumns.DURATION,
                MediaColumns.DATE_ADDED,
            ),
            "${MediaColumns.RELATIVE_PATH} = ? AND ${MediaColumns.OWNER_PACKAGE_NAME} = ?",
            arrayOf("$FOLDER/", owner),
            "${MediaColumns.DATE_ADDED} DESC, ${MediaColumns._ID} DESC",
        )?.use { rows ->
            while (rows.moveToNext()) {
                found += Recording(
                    id = rows.getLong(0),
                    bytes = rows.getLong(1),
                    name = rows.getString(2).orEmpty(),
                    durationMs = rows.getLong(3),
                    startedAtMs = rows.getLong(4) * 1_000,
                )
            }
        }
        return found
    }

    private fun freeBytes(): Long = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    companion object {
        const val MAX_TOTAL_BYTES = 10_000_000_000L
        const val MIN_FREE_BYTES = 2_000_000_000L
        private const val FOLDER = "Movies/Farhand"
    }
}
