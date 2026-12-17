package dev.mediaremote.executor

import android.graphics.Bitmap
import androidx.core.graphics.scale
import dev.mediaremote.data.Artwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

private const val ARTWORK_SIZE_PX = 480
private const val ARTWORK_QUALITY = 80

fun fitWithin(width: Int, height: Int, limit: Int): Pair<Int, Int> {
    val longest = maxOf(width, height)
    if (longest <= limit) return width to height
    return (width * limit / longest).coerceAtLeast(1) to (height * limit / longest).coerceAtLeast(1)
}

suspend fun encodeArtwork(bitmap: Bitmap): Artwork = withContext(Dispatchers.Default) {
    val (width, height) = fitWithin(bitmap.width, bitmap.height, ARTWORK_SIZE_PX)
    val bytes = ByteArrayOutputStream().also {
        bitmap.scale(width, height).compress(Bitmap.CompressFormat.JPEG, ARTWORK_QUALITY, it)
    }.toByteArray()
    val key = MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
    Artwork(key, bytes)
}
