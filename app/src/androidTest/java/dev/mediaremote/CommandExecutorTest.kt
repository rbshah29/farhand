package dev.mediaremote

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mediaremote.data.CommandType
import dev.mediaremote.executor.CommandException
import dev.mediaremote.executor.CommandExecutor
import dev.mediaremote.service.MediaListener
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

    @Test fun missingValuesAreRejected() = onMain {
        val error = runCatching { executor.execute(CommandType.VOLUME, emptyMap()) }.exceptionOrNull()
        assertTrue(error is CommandException)
    }

    private fun setState(state: Int, event: String) {
        received += event
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SEEK_TO)
                .setState(state, 10_000, 1f)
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
