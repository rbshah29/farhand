package dev.mediaremote.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings.Secure
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.store by preferencesDataStore("settings")

class Settings(private val context: Context) {
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val previousIdKey = stringPreferencesKey("previous_device_id")
    private val controllableKey = booleanPreferencesKey("controllable")
    private val stayAwakeKey = booleanPreferencesKey("stay_awake")
    private val remoteDeviceKey = stringPreferencesKey("remote_device")
    private val remoteNotificationKey = booleanPreferencesKey("remote_notification")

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
