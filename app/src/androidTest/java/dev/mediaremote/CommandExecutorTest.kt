package dev.mediaremote

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.support.v4.media.RatingCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.CustomAction
import dev.mediaremote.data.PlaybackOptions
import dev.mediaremote.data.RepeatMode
import dev.mediaremote.data.RingerMode
import dev.mediaremote.executor.CommandException
import dev.mediaremote.executor.CommandExecutor
import dev.mediaremote.service.MediaListener
import dev.mediaremote.service.RemoteService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CommandExecutorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val received = mutableListOf<String>()
    private lateinit var session: MediaSession
    private lateinit var executor: CommandExecutor
    private var musicVolume = 0
    private var alarmVolume = 0

    @Before fun setUp() = onMain {
        musicVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        alarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val listener = ComponentName(context, MediaListener::class.java).flattenToString()
        withContext(Dispatchers.IO) { shell("cmd notification allow_listener $listener") }
        session = MediaSession(context, "test").apply {
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() = setState(PlaybackState.STATE_PLAYING, "play")
                    override fun onPause() = setState(PlaybackState.STATE_PAUSED, "pause")
                    override fun onSeekTo(pos: Long) { received += "seek:$pos" }
                },
                Handler(Looper.getMainLooper()),
            )
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Song")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, 100_000)
                    .putBitmap(
                        MediaMetadata.METADATA_KEY_ALBUM_ART,
                        Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) },
                    )
                    .build(),
            )
            isActive = true
        }
        setState(PlaybackState.STATE_PAUSED, "initial")
        received.clear()
        executor = CommandExecutor(context, scope) {}
        waitFor("media session") {
            executor.start()
            executor.state().nowPlaying?.title == "Song"
        }
    }

    @After fun tearDown() = onMain {
        executor.stop()
        session.release()
        scope.cancel()
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, musicVolume, 0)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, alarmVolume, 0)
    }

    @Test fun playPauseAndSeekReachTheMediaApp() = onMain {
        executor.execute(CommandType.PLAY, emptyMap())
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.PAUSE, emptyMap())
        waitFor("paused") { executor.state().nowPlaying?.isPlaying == false }
        executor.execute(CommandType.SEEK, mapOf("seekMs" to 10_000L))
        waitFor("seek") { "seek:20000" in received }
    }

    @Test fun seekToAPositionStaysInsideTheTrack() = onMain {
        executor.execute(CommandType.SEEK, mapOf("positionMs" to 42_000L))
        waitFor("seek") { "seek:42000" in received }
        executor.execute(CommandType.SEEK, mapOf("positionMs" to 999_000L))
        waitFor("clamped seek") { "seek:100000" in received }
    }

    @Test fun pauseAllStopsWhatIsPlaying() = onMain {
        executor.execute(CommandType.PLAY, emptyMap())
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.PAUSE_ALL, emptyMap())
        waitFor("paused") { executor.state().nowPlaying?.isPlaying == false }
    }

    @Test fun toggleSwitchesBetweenPlayAndPause() = onMain {
        executor.execute(CommandType.TOGGLE, emptyMap())
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.TOGGLE, emptyMap())
        waitFor("paused") { executor.state().nowPlaying?.isPlaying == false }
    }

    @Test fun optionsTheAppLacksAreNotOffered() = onMain {
        val options = executor.state().nowPlaying!!.options
        assertEquals(PlaybackOptions(canSeek = true), options)
    }

    @Test fun shuffleRepeatSpeedLikeAndCustomButtonsWork() = onMain {
        val compat = MediaSessionCompat(context, "compat").apply {
            setRatingType(RatingCompat.RATING_HEART)
            setCallback(
                object : MediaSessionCompat.Callback() {
                    override fun onSetShuffleMode(shuffleMode: Int) = setShuffleMode(shuffleMode)
                    override fun onSetRepeatMode(repeatMode: Int) = setRepeatMode(repeatMode)
                    override fun onSetPlaybackSpeed(speed: Float) { received += "speed:$speed" }
                    override fun onSetRating(rating: RatingCompat) { received += "heart:${rating.hasHeart()}" }
                    override fun onCustomAction(action: String, extras: Bundle?) { received += "custom:$action" }
                },
                Handler(Looper.getMainLooper()),
            )
            setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(
                        PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE or PlaybackStateCompat.ACTION_SET_REPEAT_MODE or
                            PlaybackStateCompat.ACTION_SET_PLAYBACK_SPEED or PlaybackStateCompat.ACTION_SET_RATING,
                    )
                    .setState(PlaybackStateCompat.STATE_PLAYING, 0, 1f)
                    .addCustomAction("save", "Save", android.R.drawable.ic_menu_save)
                    .build(),
            )
            isActive = true
        }
        try {
            fun options() = executor.state().nowPlaying!!.options
            waitFor("options") { options().custom == listOf(CustomAction("save", "Save")) }
            assertTrue(options().canSetSpeed)
            assertEquals(false, options().liked)
            executor.execute(CommandType.SHUFFLE, mapOf("on" to true))
            waitFor("shuffle on") { options().shuffle == true }
            executor.execute(CommandType.REPEAT, mapOf("mode" to "one"))
            waitFor("repeat one") { options().repeat == RepeatMode.ONE }
            executor.execute(CommandType.SPEED, mapOf("speed" to 1.5))
            executor.execute(CommandType.LIKE, mapOf("liked" to true))
            executor.execute(CommandType.CUSTOM, mapOf("id" to "save"))
            waitFor("the rest") { received.containsAll(listOf("speed:1.5", "heart:true", "custom:save")) }
        } finally {
            compat.release()
        }
    }

    @Test fun mediaAppsAreReportedWithNameAndIcon() = onMain {
        val app = executor.state().apps.single { it.packageName == context.packageName }
        assertEquals("Farhand", app.label)
        val icon = executor.icon(app.packageName)!!
        assertNotNull(BitmapFactory.decodeByteArray(icon, 0, icon.size))
        val gone = runCatching { executor.execute(CommandType.PLAY, mapOf("app" to "gone.app")) }.exceptionOrNull()
        assertTrue(gone is CommandException)
    }

    @Test fun ourOwnRemoteSessionIsIgnored() = onMain {
        val mirror = MediaSession(context, "mirror").apply {
            setExtras(RemoteService.MIRROR_EXTRAS)
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Mirror").build())
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            isActive = true
        }
        try {
            delay(1_000)
            assertEquals("Song", executor.state().nowPlaying?.title)
        } finally {
            mirror.release()
        }
    }

    @Test fun volumeStepsAddUp() = onMain {
        executor.execute(CommandType.VOLUME, mapOf("level" to 3L))
        waitFor("volume 3") { executor.state().volume?.level == 3 }
        repeat(2) { executor.execute(CommandType.VOLUME, mapOf("steps" to 1L)) }
        waitFor("volume 5") { executor.state().volume?.level == 5 }
        executor.execute(CommandType.MUTE, mapOf("muted" to true))
        waitFor("muted") { executor.state().volume?.muted == true }
        executor.execute(CommandType.VOLUME, mapOf("steps" to 1L))
        waitFor("volume 6, unmuted") { executor.state().volume!!.let { !it.muted && it.level == 6 } }
    }

    @Test fun artworkIsEncodedAndMatchesTheTrack() = onMain {
        val artwork = executor.artwork()
        assertNotNull(artwork)
        assertEquals(artwork!!.key, executor.state().artworkKey)
        val decoded = BitmapFactory.decodeByteArray(artwork.jpeg, 0, artwork.jpeg.size)
        assertTrue(decoded.width in 1..480)
        assertTrue(Color.red(decoded.getPixel(1, 1)) > 200)
    }

    @Test fun volumeAndMuteChangeTheMusicStream() = onMain {
        executor.execute(CommandType.VOLUME, mapOf("level" to 3L))
        waitFor("volume 3") { executor.state().volume?.level == 3 }
        executor.execute(CommandType.MUTE, mapOf("muted" to true))
        waitFor("muted") { executor.state().volume?.muted == true }
        executor.execute(CommandType.VOLUME, mapOf("level" to 999L))
        waitFor("unmuted at max") { executor.state().volume!!.let { !it.muted && it.level == it.max } }
    }

    @Test fun batteryIsReported() = onMain {
        assertTrue(executor.state().battery!!.percent in 0..100)
    }

    @Test fun ringingIsLoudThenRestoresTheAlarmVolume() = onMain {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        waitFor("alarm volume 2") { audio.getStreamVolume(AudioManager.STREAM_ALARM) == 2 }
        executor.execute(CommandType.RING, emptyMap())
        assertTrue(executor.state().ringing)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        waitFor("alarm at max") { audio.getStreamVolume(AudioManager.STREAM_ALARM) == max }
        executor.execute(CommandType.STOP_RING, emptyMap())
        assertFalse(executor.state().ringing)
        waitFor("alarm restored") { audio.getStreamVolume(AudioManager.STREAM_ALARM) == 2 }
    }

    @Test fun sleepTimerCanBeSetAndCancelled() = onMain {
        executor.execute(CommandType.SLEEP_TIMER, mapOf("minutes" to 30L))
        val left = executor.state().sleepAtMs!! - System.currentTimeMillis()
        assertTrue(left in 1_795_000..1_800_000)
        executor.execute(CommandType.SLEEP_TIMER, mapOf("minutes" to 0L))
        assertNull(executor.state().sleepAtMs)
    }

    @Test fun sleepTimerPausesPlayback() = onMain {
        executor.execute(CommandType.PLAY, emptyMap())
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.SLEEP_TIMER, mapOf("minutes" to 1L))
        waitFor("paused by timer", timeoutMs = 75_000) { executor.state().nowPlaying?.isPlaying == false }
        assertNull(executor.state().sleepAtMs)
    }

    @Test fun sleepTimerCanWaitForTheTrackToEnd() = onMain {
        executor.execute(CommandType.PLAY, emptyMap())
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.SLEEP_TIMER, mapOf("trackEnd" to true))
        val state = executor.state()
        assertTrue(state.sleepAtTrackEnd)
        assertTrue(state.sleepAtMs!! - System.currentTimeMillis() in 80_000..90_000)
        setState(PlaybackState.STATE_PLAYING, "near the end", positionMs = 97_000)
        waitFor("paused at the end") { executor.state().nowPlaying?.isPlaying == false }
        assertFalse(executor.state().sleepAtTrackEnd)
    }

    @Test fun fadingLowersTheVolumeThenRestoresIt() = onMain {
        executor.execute(CommandType.VOLUME, mapOf("level" to 10L))
        waitFor("volume 10") { audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 10 }
        setState(PlaybackState.STATE_PLAYING, "last seconds", positionMs = 92_000)
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.SLEEP_TIMER, mapOf("trackEnd" to true, "fade" to true))
        waitFor("faded") { audio.getStreamVolume(AudioManager.STREAM_MUSIC) in 1..2 }
        waitFor("paused") { executor.state().nowPlaying?.isPlaying == false }
        waitFor("volume restored") { audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 10 }
    }

    @Test fun holdPausesAndReleaseResumes() = onMain {
        executor.execute(CommandType.PLAY, emptyMap())
        waitFor("playing") { executor.state().nowPlaying?.isPlaying == true }
        executor.execute(CommandType.HOLD, emptyMap())
        waitFor("held") { executor.state().nowPlaying?.isPlaying == false }
        executor.execute(CommandType.RELEASE, emptyMap())
        waitFor("resumed") { executor.state().nowPlaying?.isPlaying == true }
    }

    @Test fun alarmVolumeAndSoundModeCanBeChanged() = onMain {
        val before = executor.state().sound!!.mode
        try {
            executor.execute(CommandType.ALARM_VOLUME, mapOf("level" to 3L))
            waitFor("alarm 3") { executor.state().sound!!.alarm.level == 3 }
            for (mode in listOf(RingerMode.SILENT, RingerMode.RING)) {
                executor.execute(CommandType.RINGER_MODE, mapOf("mode" to mode.wire))
                waitFor(mode.wire) { executor.state().sound!!.mode == mode }
            }
        } finally {
            executor.execute(CommandType.RINGER_MODE, mapOf("mode" to before.wire))
        }
    }

    @Test fun onlyWebLinksAreOffered() = onMain {
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= 33) shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        val link = "https://example.com/video"
        executor.execute(CommandType.OPEN_LINK, mapOf("link" to link, "title" to "A video"))
        waitFor("link notification") { manager.activeNotifications.any { it.tag == link } }
        manager.cancelAll()
        val error = runCatching { executor.execute(CommandType.OPEN_LINK, mapOf("link" to "file:///sdcard/a")) }
        assertTrue(error.exceptionOrNull() is CommandException)
    }

    @Test fun speakingNeedsAnAudibleVolume() = onMain {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        waitFor("volume 0") { audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 }
        val error = runCatching { executor.execute(CommandType.SPEAK, mapOf("text" to "Hello")) }.exceptionOrNull()
        assertTrue(error is CommandException)
    }

    @Test fun missingValuesAreRejected() = onMain {
        val error = runCatching { executor.execute(CommandType.VOLUME, emptyMap()) }.exceptionOrNull()
        assertTrue(error is CommandException)
    }

    private fun setState(state: Int, event: String, positionMs: Long = 10_000) {
        received += event
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SEEK_TO)
                .setState(state, positionMs, 1f)
                .build(),
        )
    }

    private fun onMain(block: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { block() } }

    private suspend fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        try {
            withTimeout(timeoutMs) { while (!condition()) delay(50) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Timed out waiting for: $what", e)
        }
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }
    }
}
