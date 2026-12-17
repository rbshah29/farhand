package dev.mediaremote.ui

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.Artwork
import dev.mediaremote.data.CommandStatus
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.Volume
import dev.mediaremote.data.minutesUntil
import dev.mediaremote.data.positionAt
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val SEEK_STEP_MS = 10_000L
private const val REPLY_TIMEOUT_MS = 8_000L
private val SLEEP_MINUTES = listOf(5, 15, 30, 45, 60, 90)

@Composable
fun RemoteScreen(app: App, uid: String, deviceId: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var status by remember(deviceId) { mutableStateOf<String?>(null) }
    var pending by remember(deviceId) { mutableStateOf<Job?>(null) }

    val device by remember(uid, deviceId) {
        app.devices.observe(uid).map { list -> list.firstOrNull { it.id == deviceId } }
            .catch { status = "Could not load this device: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val state by remember(uid, deviceId) {
        app.states.observe(uid, deviceId).catch { status = "Could not load what's playing: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = DeviceState())
    val artwork by remember(uid, deviceId) {
        app.states.observeArtwork(uid, deviceId)
            .map { art -> art?.let { it.key to decodeArtwork(it) } }
            .flowOn(Dispatchers.Default)
            .catch { Log.w("RemoteScreen", "Could not load artwork", it) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(1_000)

    fun send(type: CommandType, payload: Map<String, Any>) {
        val previous = pending
        pending = scope.launch {
            status = null
            status = try {
                val id = app.commands.send(uid, deviceId, app.settings.deviceId(), type, payload)
                previous?.cancel()
                val outcome = app.commands.awaitOutcome(uid, deviceId, id, REPLY_TIMEOUT_MS)
                when {
                    outcome == null -> "No answer from the device. It may be asleep or offline."
                    outcome.status == CommandStatus.FAILED -> outcome.error ?: "The command failed"
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Could not send. Check this device's connection."
            }
        }
    }

    RemoteContent(
        device = device,
        state = state,
        artwork = artwork?.takeIf { it.first == state.artworkKey }?.second,
        status = status,
        now = now,
        onBack = onBack,
        send = ::send,
    )
}

@Composable
internal fun RemoteContent(
    device: Device?,
    state: DeviceState,
    artwork: ImageBitmap?,
    status: String?,
    now: Long,
    onBack: () -> Unit,
    send: (CommandType, Map<String, Any>) -> Unit,
) {
    val playing = state.nowPlaying
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column {
            ScreenHeader(device?.name ?: "Device", onBack)
            device?.let {
                val battery = state.battery?.let { b -> " · Battery ${b.percent}%" + if (b.charging) ", charging" else "" }
                Text(presenceLabel(it, now) + battery.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        artwork?.let { image ->
            Image(
                image,
                contentDescription = null,
                modifier = Modifier.size(240.dp).align(Alignment.CenterHorizontally).clip(MaterialTheme.shapes.large),
            )
        }
        NowPlayingPanel(playing, now)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(R.drawable.ic_previous, "Previous") { send(CommandType.PREVIOUS, emptyMap()) }
            val isPlaying = playing?.isPlaying == true
            FilledIconButton(
                onClick = { send(if (isPlaying) CommandType.PAUSE else CommandType.PLAY, emptyMap()) },
                modifier = Modifier.size(80.dp),
            ) {
                Icon(
                    painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(40.dp),
                )
            }
            ControlButton(R.drawable.ic_next, "Next") { send(CommandType.NEXT, emptyMap()) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            OutlinedButton(onClick = { send(CommandType.SEEK, mapOf("seekMs" to -SEEK_STEP_MS)) }) { Text("Back 10 s") }
            OutlinedButton(onClick = { send(CommandType.SEEK, mapOf("seekMs" to SEEK_STEP_MS)) }) { Text("Forward 10 s") }
        }
        state.volume?.let { volume ->
            VolumeRow(
                volume = volume,
                failure = status,
                onLevel = { send(CommandType.VOLUME, mapOf("level" to it)) },
                onMute = { send(CommandType.MUTE, mapOf("muted" to it)) },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            SleepTimerButton(state.sleepAtMs, now) { send(CommandType.SLEEP_TIMER, mapOf("minutes" to it)) }
            OutlinedButton(onClick = { send(if (state.ringing) CommandType.STOP_RING else CommandType.RING, emptyMap()) }) {
                Text(if (state.ringing) "Stop ringing" else "Find device")
            }
        }
        Text(status.orEmpty(), color = MaterialTheme.colorScheme.error, minLines = 2)
    }
}

@Composable
private fun NowPlayingPanel(playing: NowPlaying?, now: Long) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (playing == null) {
            Text("Nothing playing", style = MaterialTheme.typography.headlineSmall)
            return@Column
        }
        Text(
            playing.title.ifEmpty { playing.app },
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (playing.artist.isNotEmpty()) Text(playing.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (playing.durationMs > 0) {
            val position = playing.positionAt(now)
            LinearProgressIndicator(
                progress = { position.toFloat() / playing.durationMs },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(DateUtils.formatElapsedTime(position / 1000))
                Text(DateUtils.formatElapsedTime(playing.durationMs / 1000))
            }
        }
    }
}

@Composable
private fun VolumeRow(volume: Volume, failure: String?, onLevel: (Int) -> Unit, onMute: (Boolean) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(volume, failure) { dragged = null }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onMute(!volume.muted) }) {
            Icon(
                painterResource(if (volume.muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up),
                contentDescription = if (volume.muted) "Unmute" else "Mute",
            )
        }
        Slider(
            value = dragged ?: volume.level.toFloat(),
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                val level = dragged?.roundToInt()
                if (level == null || level == volume.level) dragged = null else onLevel(level)
            },
            valueRange = 0f..volume.max.toFloat(),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Volume" },
        )
        TextButton(onClick = { onLevel(volume.level - 1) }, enabled = volume.level > 0) { Text("−") }
        TextButton(onClick = { onLevel(volume.level + 1) }, enabled = volume.level < volume.max) { Text("+") }
    }
}

@Composable
private fun SleepTimerButton(sleepAtMs: Long?, now: Long, onSet: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(if (sleepAtMs == null) "Sleep timer" else "Pauses in ${minutesUntil(sleepAtMs, now)} min")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SLEEP_MINUTES.forEach { minutes ->
                DropdownMenuItem(
                    text = { Text("$minutes minutes") },
                    onClick = {
                        open = false
                        onSet(minutes)
                    },
                )
            }
            if (sleepAtMs != null) {
                DropdownMenuItem(
                    text = { Text("Cancel timer") },
                    onClick = {
                        open = false
                        onSet(0)
                    },
                )
            }
        }
    }
}

private fun decodeArtwork(artwork: Artwork): ImageBitmap? =
    BitmapFactory.decodeByteArray(artwork.jpeg, 0, artwork.jpeg.size)?.asImageBitmap()

@Composable
private fun ControlButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(64.dp)) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(36.dp))
    }
}

@Composable
internal fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back") }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
