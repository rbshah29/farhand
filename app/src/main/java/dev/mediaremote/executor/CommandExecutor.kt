package dev.mediaremote.executor

import android.content.Context
import android.util.Log
import dev.mediaremote.data.Artwork
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.NowPlaying
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

class CommandException(message: String) : Exception(message)

class CommandExecutor(context: Context, scope: CoroutineScope, onChanged: () -> Unit) {
    private val sessions = MediaSessions(context, onChanged)
    private val volume = VolumeController(context, onChanged)
    private val battery = BatteryMonitor(context, onChanged)
    private val ringer = Ringer(context, scope, onChanged)
    private val sleepTimer = SleepTimer(scope, onChanged) { sessions.pauseAll() }

    private var artwork: Artwork? = null
    private var artworkTrack: String? = null

    val isRinging: Boolean get() = ringer.isRinging

    fun start() {
        sessions.start()
        volume.start()
        battery.start()
    }

    fun stop() {
        ringer.stop()
        sleepTimer.cancel()
        sessions.stop()
        volume.stop()
        battery.stop()
    }

    fun stopRinging() = ringer.stop()

    fun execute(type: CommandType, payload: Map<String, Any?>) {
        when (type) {
            CommandType.VOLUME ->
                if ("steps" in payload) volume.step(payload.int("steps")) else volume.setLevel(payload.int("level"))
            CommandType.MUTE -> volume.setMuted(
                payload["muted"] as? Boolean ?: throw CommandException("Mute needs a muted value"),
            )
            CommandType.RING -> ringer.start()
            CommandType.STOP_RING -> ringer.stop()
            CommandType.SLEEP_TIMER -> {
                val minutes = payload.int("minutes")
                if (minutes > 0) sleepTimer.start(minutes.coerceAtMost(MAX_SLEEP_MINUTES)) else sleepTimer.cancel()
            }
            else -> sessions.run(type, payload)
        }
    }

    suspend fun artwork(): Artwork? {
        val track = sessions.nowPlaying()?.trackId()
        if (sessions.artworkStale || track != artworkTrack) {
            artworkTrack = track
            artwork = try {
                sessions.takeArtwork()?.let { encodeArtwork(it) }
            } catch (e: IllegalArgumentException) {
                Log.w("CommandExecutor", "Unusable artwork", e)
                null
            } catch (e: IllegalStateException) {
                if (e is CancellationException) throw e
                Log.w("CommandExecutor", "Unusable artwork", e)
                null
            }
        }
        return artwork
    }

    fun icon(packageName: String): ByteArray? = sessions.appInfo.icon(packageName)

    fun state(): DeviceState {
        val nowPlaying = sessions.nowPlaying()
        return DeviceState(
            nowPlaying = nowPlaying,
            apps = sessions.apps(),
            artworkKey = artwork?.key?.takeIf { nowPlaying?.trackId() == artworkTrack },
            volume = volume.current(),
            battery = battery.current,
            ringing = ringer.isRinging,
            sleepAtMs = sleepTimer.endsAtMs,
        )
    }

    private fun NowPlaying.trackId() = "$app|$title|$artist"

    private fun Map<String, Any?>.int(key: String): Int =
        (this[key] as? Number)?.toInt() ?: throw CommandException("The command is missing $key")

    private companion object {
        const val MAX_SLEEP_MINUTES = 12 * 60
    }
}
