package dev.mediaremote.camera

import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Range
import android.view.Surface
import org.webrtc.CameraEnumerationAndroid.CaptureFormat
import org.webrtc.CameraVideoCapturer

const val MAX_ZOOM = 4

fun nextZoom(zoom: Int, most: Int): Int = (zoom * 2).takeIf { it <= most } ?: 1

class CameraLens(context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)

    fun hasFlash(camera: String): Boolean =
        characteristics(camera)?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

    fun mostZoom(camera: String): Int =
        (characteristics(camera)?.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)?.toInt() ?: 1)
            .coerceIn(1, MAX_ZOOM)

    fun apply(capturer: CameraVideoCapturer, camera: String, light: Boolean, zoom: Int): Boolean = try {
        val session = capturer.field("currentSession")
        if (session != null) request(session, camera, light, zoom)
        true
    } catch (e: ReflectiveOperationException) {
        failed(e)
    } catch (e: CameraAccessException) {
        failed(e)
    } catch (e: IllegalStateException) {
        failed(e)
    } catch (e: IllegalArgumentException) {
        failed(e)
    }

    private fun request(session: Any, camera: String, light: Boolean, zoom: Int) {
        val device = session.field("cameraDevice") as? CameraDevice ?: return
        val capture = session.field("captureSession") as? CameraCaptureSession ?: return
        val surface = session.field("surface") as? Surface ?: return
        val rate = (session.field("captureFormat") as CaptureFormat).framerate
        val unit = session.field("fpsUnitFactor") as Int
        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(rate.min / unit, rate.max / unit))
            set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            set(
                CaptureRequest.FLASH_MODE,
                if (light) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF,
            )
            characteristics(camera)?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.let {
                set(CaptureRequest.SCALER_CROP_REGION, middleOf(it, zoom))
            }
        }
        capture.setRepeatingRequest(builder.build(), null, null)
    }

    private fun middleOf(sensor: Rect, zoom: Int): Rect {
        val width = sensor.width() / zoom
        val height = sensor.height() / zoom
        val left = (sensor.width() - width) / 2
        val top = (sensor.height() - height) / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun characteristics(camera: String): CameraCharacteristics? = try {
        manager.getCameraCharacteristics(camera)
    } catch (e: CameraAccessException) {
        Log.w(TAG, "Could not read the camera", e)
        null
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Could not read the camera", e)
        null
    }

    private fun failed(e: Exception): Boolean {
        Log.w(TAG, "Could not change the light or zoom", e)
        return false
    }

    private fun Any.field(name: String): Any? {
        var type: Class<*>? = javaClass
        while (type != null) {
            type.declaredFields.firstOrNull { it.name == name }?.let { return it.apply { isAccessible = true }.get(this) }
            type = type.superclass
        }
        throw NoSuchFieldException(name)
    }

    private companion object {
        const val TAG = "CameraLens"
    }
}
