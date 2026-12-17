package dev.mediaremote.data

import android.content.Context
import android.os.Build
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import dev.mediaremote.BuildConfig
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DeviceRepository(private val context: Context, private val settings: Settings) {

    suspend fun register(uid: String) {
        val isTablet = context.resources.configuration.smallestScreenWidthDp >= 600
        val model = if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) {
            Build.MODEL
        } else {
            "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}"
        }
        devicesCol(uid).document(settings.deviceId()).set(
            mapOf(
                "name" to model,
                "model" to Build.MODEL,
                "type" to if (isTablet) "tablet" else "phone",
                "appVersion" to BuildConfig.VERSION_NAME,
                "permissions" to mapOf(
                    "notificationAccess" to Permissions.hasNotificationAccess(context),
                    "batteryExempt" to Permissions.isBatteryExempt(context),
                ),
            ),
            SetOptions.merge(),
        )
    }

    suspend fun setPresence(uid: String, online: Boolean) {
        devicesCol(uid).document(settings.deviceId()).set(
            mapOf("online" to online, "lastSeen" to FieldValue.serverTimestamp()),
            SetOptions.merge(),
        )
    }

    fun observe(uid: String): Flow<List<Device>> =
        devicesCol(uid).snapshots().map { snapshot -> snapshot.documents.map(::toDevice).sortedBy { it.name } }

    private fun toDevice(doc: DocumentSnapshot) = Device(
        id = doc.id,
        name = doc.getString("name") ?: "Unnamed device",
        type = doc.getString("type") ?: "phone",
        online = doc.getBoolean("online") ?: false,
        lastSeenMs = doc.getTimestamp("lastSeen", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time,
        notificationAccess = doc.getBoolean("permissions.notificationAccess") ?: false,
    )
}
