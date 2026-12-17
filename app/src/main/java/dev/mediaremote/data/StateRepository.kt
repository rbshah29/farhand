package dev.mediaremote.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date

class StateRepository {

    fun publish(uid: String, deviceId: String, state: DeviceState) {
        stateDoc(uid, deviceId).set(
            mapOf(
                "nowPlaying" to state.nowPlaying?.let {
                    mapOf(
                        "app" to it.app,
                        "title" to it.title,
                        "artist" to it.artist,
                        "isPlaying" to it.isPlaying,
                        "position" to it.positionMs,
                        "duration" to it.durationMs,
                        "speed" to it.speed,
                        "artworkKey" to state.artworkKey,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                },
                "volume" to state.volume?.let {
                    mapOf("current" to it.level, "max" to it.max, "muted" to it.muted)
                },
                "battery" to state.battery?.let { mapOf("level" to it.percent, "charging" to it.charging) },
                "ringing" to state.ringing,
                "sleepAt" to state.sleepAtMs?.let { Timestamp(Date(it)) },
            ),
        )
    }

    fun publishArtwork(uid: String, deviceId: String, artwork: Artwork) {
        artworkDoc(uid, deviceId).set(mapOf("key" to artwork.key, "image" to Blob.fromBytes(artwork.jpeg)))
    }

    fun clear(uid: String, deviceId: String) {
        stateDoc(uid, deviceId).delete()
        artworkDoc(uid, deviceId).delete()
    }

    fun observe(uid: String, deviceId: String): Flow<DeviceState> =
        stateDoc(uid, deviceId).snapshots().map(::toState)

    fun observeArtwork(uid: String, deviceId: String): Flow<Artwork?> =
        artworkDoc(uid, deviceId).snapshots().map { doc ->
            val key = doc.getString("key") ?: return@map null
            val image = doc.getBlob("image") ?: return@map null
            Artwork(key, image.toBytes())
        }

    private fun toState(doc: DocumentSnapshot) = DeviceState(
        nowPlaying = doc.getString("nowPlaying.app")?.let { app ->
            NowPlaying(
                app = app,
                title = doc.getString("nowPlaying.title").orEmpty(),
                artist = doc.getString("nowPlaying.artist").orEmpty(),
                isPlaying = doc.getBoolean("nowPlaying.isPlaying") ?: false,
                positionMs = doc.getLong("nowPlaying.position") ?: 0,
                durationMs = doc.getLong("nowPlaying.duration") ?: 0,
                speed = doc.getDouble("nowPlaying.speed")?.toFloat() ?: 1f,
                updatedAtMs = doc.getTimestamp(
                    "nowPlaying.updatedAt",
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )?.toDate()?.time,
            )
        },
        artworkKey = doc.getString("nowPlaying.artworkKey"),
        volume = doc.getLong("volume.max")?.let { max ->
            Volume(
                level = doc.getLong("volume.current")?.toInt() ?: 0,
                max = max.toInt(),
                muted = doc.getBoolean("volume.muted") ?: false,
            )
        },
        battery = doc.getLong("battery.level")?.let { level ->
            Battery(level.toInt(), doc.getBoolean("battery.charging") ?: false)
        },
        ringing = doc.getBoolean("ringing") ?: false,
        sleepAtMs = doc.getTimestamp("sleepAt")?.toDate()?.time,
    )
}
