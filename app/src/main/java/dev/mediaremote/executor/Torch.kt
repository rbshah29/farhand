package dev.mediaremote.executor

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class Torch(context: Context, private val scope: CoroutineScope) {
    val available: Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)

    private val cameras = context.getSystemService(CameraManager::class.java)
    private var job: Job? = null

    fun start() {
        if (!available || job != null) return
        val camera = find() ?: return
        job = scope.launch {
            var on = true
            while (set(camera, on)) {
                delay(BLINK_MS)
                on = !on
            }
        }
    }

    fun stop() {
        if (job == null) return
        job?.cancel()
        job = null
        find()?.let { set(it, false) }
    }

    private fun find(): String? = try {
        cameras.cameraIdList.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: CameraAccessException) {
        Log.w(TAG, "No camera available", e)
        null
    }

    private fun set(camera: String, on: Boolean): Boolean = try {
        cameras.setTorchMode(camera, on)
        true
    } catch (e: CameraAccessException) {
        Log.w(TAG, "The flash is in use", e)
        false
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "The flash is not available", e)
        false
    }

    private companion object {
        const val TAG = "Torch"
        const val BLINK_MS = 400L
    }
}
