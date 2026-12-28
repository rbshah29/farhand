package dev.mediaremote.executor

import android.content.Context
import android.util.Log
import dev.mediaremote.data.Artwork
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.RingerMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

class CommandException(message: String) : Exception(message)

class CommandExecutor(context: Context, scope: CoroutineScope, onChanged: () -> Unit) {
    private val sessions = MediaSessions(context, onChanged)
    private val volume = VolumeController(context, onChanged)
    private val battery = BatteryMonitor(context, onChanged)
    private val ringer = Ringer(context, scope, onChanged)
    private val sleepTimer = SleepTimer(
        scope, Fader({ volume.current().level }, volume::setLevel), onChanged,
    ) { sessions.pauseAll() }
    private val speaker = Speaker(context)
    private val links = Links(context)

    private var artwork: Artwork? = null
    private var artworkTrack: String? = null

    val isRinging: Boolean get() = ringer.isRinging
    val ringMessage: String get() = ringer.message

    fun start() {
        sessions.start()
        volume.start()
        battery.start()
    }

    fun stop() {
        ringer.stop()
        speaker.stop()
        sleepTimer.cancel()
        sessions.stop()
        volume.stop()
        battery.stop()
    }

    fun stopRinging() = ringer.stop()

    suspend fun execute(type: CommandType, payload: Map<String, Any?>) {
        when (type) {
            CommandType.VOLUME ->
                if ("steps" in payload) volume.step(payload.int("steps")) else volume.setLevel(payload.int("level"))
            CommandType.MUTE -> volume.setMuted(
                payload["muted"] as? Boolean ?: throw CommandException("Mute needs a muted value"),
            )
            CommandType.RING -> ringer.start(
                flash = payload["flash"] == true,
                text = payload["message"] as? String ?: "",
            )
            CommandType.STOP_RING -> ringer.stop()
            CommandType.SLEEP_TIMER -> {
                val fade = payload["fade"] == true && volume.adjustable
                if (payload["trackEnd"] == true) {
                    sleepTimer.startUntilTrackEnds(fade, sessions.untilTrackEnds(payload["app"] as? String))
                } else {
                    val minutes = payload.int("minutes")
                    if (minutes > 0) {
                        sleepTimer.start(minutes.coerceAtMost(MAX_SLEEP_MINUTES), fade)
                    } else {
                        sleepTimer.cancel()
                    }
                }
            }
            CommandType.OPEN_LINK -> links.offer(payload.text("link"), payload["title"] as? String)
            CommandType.SPEAK -> speaker.say(payload.text("text"))
            CommandType.ALARM_VOLUME -> volume.setAlarmLevel(payload.int("level"))
            CommandType.RINGER_MODE -> volume.setRingerMode(
                RingerMode.fromWire(payload["mode"] as? String) ?: throw CommandException("Unknown sound mode"),
            )
            CommandType.PAUSE_ALL -> sessions.pauseEverything()
            CommandType.HOLD -> sessions.holdAll()
            CommandType.RELEASE -> sessions.releaseHeld()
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
            sleepAtTrackEnd = sleepTimer.untilTrackEnds,
            sound = volume.sound(),
            canFlash = ringer.canFlash,
        )
    }

    private fun NowPlaying.trackId() = "$app|$title|$artist"

    private fun Map<String, Any?>.text(key: String): String =
        this[key] as? String ?: throw CommandException("The command is missing $key")

    private fun Map<String, Any?>.int(key: String): Int =
        (this[key] as? Number)?.toInt() ?: throw CommandException("The command is missing $key")

    private companion object {
        const val MAX_SLEEP_MINUTES = 12 * 60
    }
}
