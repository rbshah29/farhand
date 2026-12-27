package dev.mediaremote.executor

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayOutputStream

private const val ICON_SIZE_PX = 72

class AppInfo(context: Context) {
    private val packages = context.packageManager
    private val labels = mutableMapOf<String, String>()

    fun label(packageName: String): String = labels.getOrPut(packageName) {
        try {
            packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    fun icon(packageName: String): ByteArray? = try {
        val bitmap = packages.getApplicationIcon(packageName).toBitmap(ICON_SIZE_PX, ICON_SIZE_PX)
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
