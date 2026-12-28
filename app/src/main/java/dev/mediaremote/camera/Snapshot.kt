package dev.mediaremote.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore.Images
import android.provider.MediaStore.MediaColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.EglRenderer
import org.webrtc.SurfaceViewRenderer
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

const val PHOTO_FOLDER = "Pictures/Farhand"
private const val FRAME_MS = 3_000L
private const val JPEG_QUALITY = 92

suspend fun SwitchSink.snapshot(): Bitmap? {
    val view = target as? SurfaceViewRenderer ?: return null
    return withTimeoutOrNull(FRAME_MS) {
        suspendCancellableCoroutine { waiting ->
            val listener = EglRenderer.FrameListener { waiting.resume(it) }
            waiting.invokeOnCancellation { view.removeFrameListener(listener) }
            view.addFrameListener(listener, 1f)
        }
    }
}

suspend fun savePhoto(context: Context, photo: Bitmap): Boolean = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val name = "Farhand " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date()) + ".jpg"
    val values = ContentValues().apply {
        put(MediaColumns.DISPLAY_NAME, name)
        put(MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaColumns.RELATIVE_PATH, PHOTO_FOLDER)
        put(MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
    val saved = try {
        resolver.openOutputStream(uri)?.use { photo.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) } == true
    } catch (e: IOException) {
        Log.w("Snapshot", "Could not save the photo", e)
        false
    }
    if (saved) {
        resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
    } else {
        resolver.delete(uri, null, null)
    }
    saved
}
