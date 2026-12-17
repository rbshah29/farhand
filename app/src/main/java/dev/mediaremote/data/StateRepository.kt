package dev.mediaremote.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class StateRepository {

    fun publish(uid: String, deviceId: String, nowPlaying: NowPlaying?) {
        val value = nowPlaying?.let {
            mapOf(
                "app" to it.app,
                "title" to it.title,
                "artist" to it.artist,
                "isPlaying" to it.isPlaying,
                "position" to it.positionMs,
                "duration" to it.durationMs,
                "speed" to it.speed,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        }
        stateDoc(uid, deviceId).set(mapOf("nowPlaying" to value))
    }

    fun observe(uid: String, deviceId: String): Flow<NowPlaying?> =
        stateDoc(uid, deviceId).snapshots().map { doc ->
            val app = doc.getString("nowPlaying.app") ?: return@map null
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
        }
}
