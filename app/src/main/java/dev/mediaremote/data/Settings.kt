package dev.mediaremote.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings.Secure
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.store by preferencesDataStore("settings")

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

class Settings(private val context: Context) {
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val previousIdKey = stringPreferencesKey("previous_device_id")
    private val controllableKey = booleanPreferencesKey("controllable")
    private val stayAwakeKey = booleanPreferencesKey("stay_awake")
    private val fadeSleepTimerKey = booleanPreferencesKey("fade_sleep_timer")
    private val callDeviceKey = stringPreferencesKey("call_device")
    private val heldDeviceKey = stringPreferencesKey("held_device")
    private val cameraSoundKey = booleanPreferencesKey("camera_sound")
    private val cameraRemoteKey = booleanPreferencesKey("camera_remote")
    private val cameraAskedKey = booleanPreferencesKey("camera_asked")
    private val cameraFrontKey = booleanPreferencesKey("camera_front")
    private val watchedCamerasKey = stringSetPreferencesKey("watched_cameras")
    private val watchedBatteriesKey = stringSetPreferencesKey("watched_batteries")
    private val remoteDeviceKey = stringPreferencesKey("remote_device")
    private val remoteNotificationKey = booleanPreferencesKey("remote_notification")
    private val themeKey = stringPreferencesKey("theme")
    private val roleKey = stringPreferencesKey("role")
    private val onboardedKey = booleanPreferencesKey("onboarded")
    private val relayKeyKey = stringPreferencesKey("relay_key")

    val theme: Flow<ThemeMode> = context.store.data
        .map { prefs -> ThemeMode.entries.firstOrNull { it.name == prefs[themeKey] } ?: ThemeMode.SYSTEM }
        .distinctUntilChanged()

    suspend fun setTheme(value: ThemeMode) {
        context.store.edit { it[themeKey] = value.name }
    }

    val role: Flow<DeviceRole?> = context.store.data.map { DeviceRole.from(it[roleKey]) }.distinctUntilChanged()

    suspend fun setRole(value: DeviceRole?) {
        context.store.edit { if (value == null) it.remove(roleKey) else it[roleKey] = value.name }
    }

    val onboarded: Flow<Boolean> = context.store.data.map { it[onboardedKey] ?: false }.distinctUntilChanged()

    suspend fun setOnboarded(value: Boolean) {
        context.store.edit { it[onboardedKey] = value }
    }

    val relayKey: Flow<String?> = context.store.data.map { it[relayKeyKey] }

    suspend fun setRelayKey(locked: String?) {
        context.store.edit { if (locked == null) it.remove(relayKeyKey) else it[relayKeyKey] = locked }
    }

    val controllable: Flow<Boolean> = context.store.data.map { it[controllableKey] ?: false }

    suspend fun setControllable(value: Boolean) {
        context.store.edit { it[controllableKey] = value }
    }

    val stayAwake: Flow<Boolean> = context.store.data.map { it[stayAwakeKey] ?: true }

    suspend fun setStayAwake(value: Boolean) {
        context.store.edit { it[stayAwakeKey] = value }
    }

    val remoteDevice: Flow<String?> = context.store.data.map { it[remoteDeviceKey] }.distinctUntilChanged()

    suspend fun setRemoteDevice(value: String?) {
        context.store.edit { if (value == null) it.remove(remoteDeviceKey) else it[remoteDeviceKey] = value }
    }

    val remoteNotification: Flow<Boolean> = context.store.data.map { it[remoteNotificationKey] ?: true }

    suspend fun setRemoteNotification(value: Boolean) {
        context.store.edit { it[remoteNotificationKey] = value }
    }

    val fadeSleepTimer: Flow<Boolean> = context.store.data.map { it[fadeSleepTimerKey] ?: true }

    suspend fun setFadeSleepTimer(value: Boolean) {
        context.store.edit { it[fadeSleepTimerKey] = value }
    }

    val callDevice: Flow<String?> = context.store.data.map { it[callDeviceKey] }

    suspend fun setCallDevice(value: String?) {
        context.store.edit { if (value == null) it.remove(callDeviceKey) else it[callDeviceKey] = value }
    }

    val heldDevice: Flow<String?> = context.store.data.map { it[heldDeviceKey] }

    suspend fun setHeldDevice(value: String?) {
        context.store.edit { if (value == null) it.remove(heldDeviceKey) else it[heldDeviceKey] = value }
    }

    val cameraSound: Flow<Boolean> = context.store.data.map { it[cameraSoundKey] ?: true }

    suspend fun setCameraSound(value: Boolean) {
        context.store.edit { it[cameraSoundKey] = value }
    }

    val cameraRemote: Flow<Boolean> = context.store.data.map { it[cameraRemoteKey] ?: true }.distinctUntilChanged()

    suspend fun setCameraRemote(value: Boolean) {
        context.store.edit { it[cameraRemoteKey] = value }
    }

    val cameraAsked: Flow<Boolean> = context.store.data.map { it[cameraAskedKey] ?: false }

    suspend fun setCameraAsked() {
        context.store.edit { it[cameraAskedKey] = true }
    }

    suspend fun resetCameraAccess() {
        context.store.edit {
            it.remove(cameraRemoteKey)
            it.remove(cameraAskedKey)
        }
    }

    val cameraFront: Flow<Boolean> = context.store.data.map { it[cameraFrontKey] ?: false }

    suspend fun setCameraFront(value: Boolean) {
        context.store.edit { it[cameraFrontKey] = value }
    }

    val watchedCameras: Flow<Set<String>> =
        context.store.data.map { it[watchedCamerasKey].orEmpty() }.distinctUntilChanged()

    suspend fun setCameraWatched(deviceId: String, watched: Boolean) {
        context.store.edit {
            val current = it[watchedCamerasKey].orEmpty()
            it[watchedCamerasKey] = if (watched) current + deviceId else current - deviceId
        }
    }

    val watchedBatteries: Flow<Set<String>> =
        context.store.data.map { it[watchedBatteriesKey].orEmpty() }.distinctUntilChanged()

    suspend fun setBatteryWatched(deviceId: String, watched: Boolean) {
        context.store.edit {
            val current = it[watchedBatteriesKey].orEmpty()
            it[watchedBatteriesKey] = if (watched) current + deviceId else current - deviceId
        }
    }

    suspend fun clearAlerts() {
        context.store.edit {
            it.remove(watchedCamerasKey)
            it.remove(watchedBatteriesKey)
        }
    }

    suspend fun deviceId(): String =
        context.store.edit { prefs ->
            val current = prefs[deviceIdKey]
            val id = stableId() ?: current ?: UUID.randomUUID().toString()
            if (id == current) return@edit
            if (current != null) prefs[previousIdKey] = current
            prefs[deviceIdKey] = id
        }[deviceIdKey]!!

    suspend fun previousDeviceId(): String? = context.store.data.first()[previousIdKey]

    @SuppressLint("HardwareIds")
    private fun stableId(): String? =
        Secure.getString(context.contentResolver, Secure.ANDROID_ID)?.takeIf { it.isNotBlank() }
            ?.let { UUID.nameUUIDFromBytes("farhand:$it".toByteArray()).toString() }
}
