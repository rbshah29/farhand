package dev.mediaremote.ui

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.CommandStatus
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.positionAt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val SEEK_STEP_MS = 10_000L
private const val REPLY_TIMEOUT_MS = 8_000L

@Composable
fun RemoteScreen(app: App, uid: String, deviceId: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var status by remember(deviceId) { mutableStateOf<String?>(null) }
    var pending by remember(deviceId) { mutableStateOf<Job?>(null) }

    val device by remember(uid, deviceId) {
        app.devices.observe(uid).map { list -> list.firstOrNull { it.id == deviceId } }
            .catch { status = "Could not load this device: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val playing by remember(uid, deviceId) {
        app.states.observe(uid, deviceId).catch { status = "Could not load what's playing: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(1_000)

    fun send(type: CommandType, payload: Map<String, Any> = emptyMap()) {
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

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column {
            ScreenHeader(device?.name ?: "Device", onBack)
            device?.let { Text(presenceLabel(it, now), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.weight(1f))
        NowPlayingPanel(playing, now)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(R.drawable.ic_previous, "Previous") { send(CommandType.PREVIOUS) }
            val isPlaying = playing?.isPlaying == true
            FilledIconButton(
                onClick = { send(if (isPlaying) CommandType.PAUSE else CommandType.PLAY) },
                modifier = Modifier.size(80.dp),
            ) {
                Icon(
                    painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(40.dp),
                )
            }
            ControlButton(R.drawable.ic_next, "Next") { send(CommandType.NEXT) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            OutlinedButton(onClick = { send(CommandType.SEEK, mapOf("seekMs" to -SEEK_STEP_MS)) }) { Text("Back 10 s") }
            OutlinedButton(onClick = { send(CommandType.SEEK, mapOf("seekMs" to SEEK_STEP_MS)) }) { Text("Forward 10 s") }
        }
        Text(status.orEmpty(), color = MaterialTheme.colorScheme.error, minLines = 2)
        Spacer(Modifier.weight(1f))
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
