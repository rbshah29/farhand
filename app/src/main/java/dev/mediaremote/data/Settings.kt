package dev.mediaremote.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.store by preferencesDataStore("settings")

class Settings(private val context: Context) {
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val controllableKey = booleanPreferencesKey("controllable")
    private val stayAwakeKey = booleanPreferencesKey("stay_awake")

    val controllable: Flow<Boolean> = context.store.data.map { it[controllableKey] ?: false }

    suspend fun setControllable(value: Boolean) {
        context.store.edit { it[controllableKey] = value }
    }

    val stayAwake: Flow<Boolean> = context.store.data.map { it[stayAwakeKey] ?: true }

    suspend fun setStayAwake(value: Boolean) {
        context.store.edit { it[stayAwakeKey] = value }
    }

    suspend fun deviceId(): String =
        context.store.edit { prefs ->
            if (prefs[deviceIdKey] == null) prefs[deviceIdKey] = UUID.randomUUID().toString()
        }[deviceIdKey]!!
}
