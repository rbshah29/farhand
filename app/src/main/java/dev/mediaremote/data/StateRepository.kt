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
                        "options" to mapOf(
                            "canSeek" to it.options.canSeek,
                            "canSetSpeed" to it.options.canSetSpeed,
                            "shuffle" to it.options.shuffle,
                            "repeat" to it.options.repeat?.wire,
                            "liked" to it.options.liked,
                            "custom" to it.options.custom.map { action ->
                                mapOf("id" to action.id, "name" to action.name)
                            },
                        ),
                    )
                },
                "apps" to state.apps.map {
                    mapOf("app" to it.packageName, "label" to it.label, "isPlaying" to it.isPlaying)
                },
                "volume" to state.volume?.let {
                    mapOf("current" to it.level, "max" to it.max, "muted" to it.muted)
                },
                "battery" to state.battery?.let { mapOf("level" to it.percent, "charging" to it.charging) },
                "ringing" to state.ringing,
                "sleepAt" to state.sleepAtMs?.let { Timestamp(Date(it)) },
                "sleepAtTrackEnd" to state.sleepAtTrackEnd,
                "sound" to state.sound?.let {
                    mapOf(
                        "alarm" to it.alarm.level,
                        "alarmMax" to it.alarm.max,
                        "mode" to it.mode.wire,
                        "canVibrate" to it.canVibrate,
                    )
                },
                "canFlash" to state.canFlash,
            ),
        )
    }

    fun publishArtwork(uid: String, deviceId: String, artwork: Artwork) {
        artworkDoc(uid, deviceId).set(mapOf("key" to artwork.key, "image" to Blob.fromBytes(artwork.jpeg)))
    }

    fun publishIcons(uid: String, deviceId: String, icons: Map<String, ByteArray>) {
        iconsDoc(uid, deviceId).set(mapOf("icons" to icons.mapValues { Blob.fromBytes(it.value) }))
    }

    fun clear(uid: String, deviceId: String) {
        stateDoc(uid, deviceId).delete()
        artworkDoc(uid, deviceId).delete()
        iconsDoc(uid, deviceId).delete()
    }

    fun observe(uid: String, deviceId: String): Flow<DeviceState> =
        stateDoc(uid, deviceId).snapshots().map(::toState)

    fun observeArtwork(uid: String, deviceId: String): Flow<Artwork?> =
        artworkDoc(uid, deviceId).snapshots().map { doc ->
            val key = doc.getString("key") ?: return@map null
            val image = doc.getBlob("image") ?: return@map null
            Artwork(key, image.toBytes())
        }

    fun observeIcons(uid: String, deviceId: String): Flow<Map<String, ByteArray>> =
        iconsDoc(uid, deviceId).snapshots().map { doc ->
            (doc.get("icons") as? Map<*, *>).orEmpty().entries.mapNotNull { (app, image) ->
                if (app is String && image is Blob) app to image.toBytes() else null
            }.toMap()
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
                options = toOptions(doc),
            )
        },
        apps = (doc.get("apps") as? List<*>).orEmpty().mapNotNull { entry ->
            val app = entry as? Map<*, *> ?: return@mapNotNull null
            val packageName = app["app"] as? String ?: return@mapNotNull null
            MediaApp(packageName, app["label"] as? String ?: packageName, app["isPlaying"] == true)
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
        sleepAtTrackEnd = doc.getBoolean("sleepAtTrackEnd") ?: false,
        sound = RingerMode.fromWire(doc.getString("sound.mode"))?.let { mode ->
            Sound(
                alarm = Volume(
                    level = doc.getLong("sound.alarm")?.toInt() ?: 0,
                    max = doc.getLong("sound.alarmMax")?.toInt() ?: 0,
                    muted = false,
                ),
                mode = mode,
                canVibrate = doc.getBoolean("sound.canVibrate") ?: false,
            )
        },
        canFlash = doc.getBoolean("canFlash") ?: false,
    )

    private fun toOptions(doc: DocumentSnapshot) = PlaybackOptions(
        canSeek = doc.getBoolean("nowPlaying.options.canSeek") ?: true,
        canSetSpeed = doc.getBoolean("nowPlaying.options.canSetSpeed") ?: false,
        shuffle = doc.getBoolean("nowPlaying.options.shuffle"),
        repeat = RepeatMode.fromWire(doc.getString("nowPlaying.options.repeat")),
        liked = doc.getBoolean("nowPlaying.options.liked"),
        custom = (doc.get("nowPlaying.options.custom") as? List<*>).orEmpty().mapNotNull { entry ->
            val action = entry as? Map<*, *> ?: return@mapNotNull null
            CustomAction(
                id = action["id"] as? String ?: return@mapNotNull null,
                name = action["name"] as? String ?: return@mapNotNull null,
            )
        },
    )
}
