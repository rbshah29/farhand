package dev.mediaremote.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import dev.mediaremote.BuildConfig
import dev.mediaremote.camera.CameraRepository
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

const val MAX_NAME_LENGTH = 40

class DeviceRepository(
    private val context: Context,
    private val settings: Settings,
    private val cameras: CameraRepository,
) {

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
                "stableId" to true,
                "role" to (settings.role.first() ?: DeviceRole.BOTH).name,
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

    fun rename(uid: String, deviceId: String, name: String) {
        val value = name.trim().take(MAX_NAME_LENGTH).ifEmpty { null } ?: FieldValue.delete()
        devicesCol(uid).document(deviceId).set(mapOf("customName" to value), SetOptions.merge())
    }

    suspend fun removeLeftovers(uid: String) {
        try {
            val all = devicesCol(uid).get(Source.SERVER).await().documents.map(::toDevice)
            val self = all.firstOrNull { it.id == settings.deviceId() } ?: return
            val previousId = settings.previousDeviceId()
            val leftovers = all.filter { isLeftover(it, self, previousId, System.currentTimeMillis()) }
            val name = leftovers.sortedByDescending { it.lastSeenMs ?: 0 }.firstNotNullOfOrNull { it.customName }
            if (self.customName == null && name != null) rename(uid, self.id, name)
            leftovers.forEach { remove(uid, it.id) }
        } catch (e: FirebaseFirestoreException) {
            Log.w("DeviceRepository", "Leftover entries not removed; will try again later", e)
        }
    }

    suspend fun remove(uid: String, deviceId: String) {
        cameras.remove(uid, deviceId)
        while (true) {
            val commands = commandsCol(uid, deviceId).limit(400).get(Source.SERVER).await()
            if (commands.isEmpty) break
            db.runBatch { batch -> commands.documents.forEach { batch.delete(it.reference) } }.await()
        }
        db.runBatch { batch ->
            batch.delete(stateDoc(uid, deviceId))
            batch.delete(artworkDoc(uid, deviceId))
            batch.delete(iconsDoc(uid, deviceId))
            batch.delete(devicesCol(uid).document(deviceId))
        }.await()
    }

    fun observe(uid: String): Flow<List<Device>> =
        devicesCol(uid).snapshots().map { snapshot -> snapshot.documents.map(::toDevice).sortedBy { it.name } }

    private fun toDevice(doc: DocumentSnapshot) = Device(
        id = doc.id,
        name = doc.getString("customName") ?: doc.getString("name") ?: "Unnamed device",
        type = doc.getString("type") ?: "phone",
        online = doc.getBoolean("online") ?: false,
        lastSeenMs = doc.getTimestamp("lastSeen", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time,
        notificationAccess = doc.getBoolean("permissions.notificationAccess") ?: false,
        model = doc.getString("model"),
        customName = doc.getString("customName"),
        stableId = doc.getBoolean("stableId") ?: false,
        role = DeviceRole.from(doc.getString("role")) ?: DeviceRole.BOTH,
    )
}
