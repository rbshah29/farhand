package dev.mediaremote.ui

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.MediaApp
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.RepeatMode
import dev.mediaremote.data.Volume
import dev.mediaremote.data.appLabel
import dev.mediaremote.data.minutesUntil
import dev.mediaremote.data.positionAt
import dev.mediaremote.remote.VolumeSteps
import dev.mediaremote.remote.control
import dev.mediaremote.remote.summarize
import dev.mediaremote.service.RemoteService
import dev.mediaremote.service.RemoteWidget
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val SEEK_STEP_MS = 10_000L
private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private val SLEEP_MINUTES = listOf(5, 15, 30, 45, 60, 90)

@Composable
fun RemoteScreen(app: App, uid: String, deviceId: String, onBack: () -> Unit) {
    val context = LocalContext.current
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
            .map { art -> art?.let { it.key to decodeImage(it.jpeg) } }
            .flowOn(Dispatchers.Default)
            .catch { Log.w("RemoteScreen", "Could not load artwork", it) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val icons by remember(uid, deviceId) {
        app.states.observeIcons(uid, deviceId)
            .map { icons -> icons.mapValues { decodeImage(it.value) } }
            .flowOn(Dispatchers.Default)
            .catch { Log.w("RemoteScreen", "Could not load app icons", it) }
    }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val showNotification by app.settings.remoteNotification.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(1_000)

    fun send(type: CommandType, payload: Map<String, Any>) {
        val previous = pending
        pending = scope.launch {
            status = null
            status = app.control(uid, deviceId, type, payload) { previous?.cancel() }
        }
    }

    var expectedLevel by remember(deviceId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(state.volume, status) { expectedLevel = null }
    val steps = remember(deviceId) { VolumeSteps(scope) { send(CommandType.VOLUME, mapOf("steps" to it)) } }
    fun stepVolume(by: Int) {
        val volume = state.volume ?: return
        expectedLevel = ((expectedLevel ?: volume.level) + by).coerceIn(0, volume.max)
        steps.add(by)
    }

    val activity = LocalActivity.current as? MainActivity
    val hasVolume = state.volume != null
    DisposableEffect(activity, deviceId, hasVolume) {
        activity?.onVolumeKey = if (hasVolume) ::stepVolume else null
        onDispose { activity?.onVolumeKey = null }
    }

    LifecycleResumeEffect(deviceId, showNotification) {
        val job = scope.launch {
            app.settings.setRemoteDevice(deviceId)
            if (showNotification == true) RemoteService.start(context)
        }
        onPauseOrDispose { job.cancel() }
    }
    val summary = summarize(device, state, now)
    LaunchedEffect(summary) { if (device != null) RemoteWidget.show(context, summary) }

    RemoteContent(
        device = device,
        state = state.copy(volume = state.volume?.let { it.copy(level = expectedLevel ?: it.level) }),
        artwork = artwork?.takeIf { it.first == state.artworkKey }?.second,
        icons = icons,
        status = status,
        now = now,
        showNotification = showNotification ?: true,
        onBack = onBack,
        onRename = { app.devices.rename(uid, deviceId, it) },
        onShowNotification = { show ->
            scope.launch {
                app.settings.setRemoteNotification(show)
                if (!show) RemoteService.stop(context)
            }
        },
        onStepVolume = ::stepVolume,
        send = ::send,
    )
}

@Composable
internal fun RemoteContent(
    device: Device?,
    state: DeviceState,
    artwork: ImageBitmap?,
    icons: Map<String, ImageBitmap?>,
    status: String?,
    now: Long,
    showNotification: Boolean,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onShowNotification: (Boolean) -> Unit,
    onStepVolume: (Int) -> Unit,
    send: (CommandType, Map<String, Any>) -> Unit,
) {
    val playing = state.nowPlaying
    fun sendToApp(type: CommandType, vararg payload: Pair<String, Any>) =
        send(type, if (playing == null) mapOf(*payload) else mapOf(*payload, "app" to playing.app))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ScreenHeader(device?.name ?: "Device", onBack) }
                if (device != null) RenameButton(device.name, onRename)
            }
            device?.let {
                val battery = state.battery?.let { b -> " · Battery ${b.percent}%" + if (b.charging) ", charging" else "" }
                Text(presenceLabel(it, now) + battery.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.apps.isNotEmpty()) {
            AppPicker(state.apps, selected = playing?.app, icons) { send(CommandType.SELECT_APP, mapOf("app" to it)) }
        }
        artwork?.let { image ->
            Image(
                image,
                contentDescription = null,
                modifier = Modifier.size(160.dp).align(Alignment.CenterHorizontally).clip(MaterialTheme.shapes.large),
            )
        }
        NowPlayingPanel(playing, playing?.let { state.appLabel(it.app) }.orEmpty(), now, failure = status) {
            sendToApp(CommandType.SEEK, "positionMs" to it)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(R.drawable.ic_previous, "Previous") { sendToApp(CommandType.PREVIOUS) }
            val isPlaying = playing?.isPlaying == true
            FilledIconButton(
                onClick = { sendToApp(if (isPlaying) CommandType.PAUSE else CommandType.PLAY) },
                modifier = Modifier.size(80.dp),
            ) {
                Icon(
                    painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(40.dp),
                )
            }
            ControlButton(R.drawable.ic_next, "Next") { sendToApp(CommandType.NEXT) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            OutlinedButton(onClick = { sendToApp(CommandType.SEEK, "seekMs" to -SEEK_STEP_MS) }) { Text("Back 10 s") }
            OutlinedButton(onClick = { sendToApp(CommandType.SEEK, "seekMs" to SEEK_STEP_MS) }) { Text("Forward 10 s") }
        }
        state.volume?.let { volume ->
            VolumeRow(
                volume = volume,
                failure = status,
                onLevel = { send(CommandType.VOLUME, mapOf("level" to it)) },
                onStep = onStepVolume,
                onMute = { send(CommandType.MUTE, mapOf("muted" to it)) },
            )
        }
        if (playing != null) PlaybackOptionsRow(playing, ::sendToApp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            SleepTimerButton(state.sleepAtMs, now) { send(CommandType.SLEEP_TIMER, mapOf("minutes" to it)) }
            OutlinedButton(onClick = { send(if (state.ringing) CommandType.STOP_RING else CommandType.RING, emptyMap()) }) {
                Text(if (state.ringing) "Stop ringing" else "Find device")
            }
        }
        Text(status.orEmpty(), color = MaterialTheme.colorScheme.error, minLines = 2)
        ToggleRow(
            title = "Show in notifications",
            body = "Keeps these controls in the notification shade and on the lock screen. " +
                "They close after 15 minutes without playback.",
            checked = showNotification,
            enabled = true,
            onChange = onShowNotification,
        )
    }
}

@Composable
private fun AppPicker(
    apps: List<MediaApp>,
    selected: String?,
    icons: Map<String, ImageBitmap?>,
    onSelect: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        apps.forEach { app ->
            FilterChip(
                selected = app.packageName == selected,
                onClick = { if (app.packageName != selected) onSelect(app.packageName) },
                label = { Text(if (app.isPlaying) "${app.label} · playing" else app.label) },
                leadingIcon = icons[app.packageName]?.let { icon ->
                    { Image(icon, contentDescription = null, modifier = Modifier.size(20.dp)) }
                },
            )
        }
    }
}

@Composable
private fun NowPlayingPanel(playing: NowPlaying?, appLabel: String, now: Long, failure: String?, onSeek: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (playing == null) {
            Text("Nothing playing", style = MaterialTheme.typography.headlineSmall)
            return@Column
        }
        Text(
            playing.title.ifEmpty { appLabel },
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (playing.artist.isNotEmpty()) Text(playing.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (playing.durationMs > 0) {
            var dragged by remember(playing.app, playing.title, playing.durationMs) { mutableStateOf<Float?>(null) }
            var released by remember { mutableStateOf(false) }
            LaunchedEffect(playing.updatedAtMs, failure) {
                if (released) dragged = null
                released = false
            }
            val position = dragged?.toLong() ?: playing.positionAt(now)
            ValueSlider(
                value = position.toFloat(),
                range = 0f..playing.durationMs.toFloat(),
                label = "Position",
                enabled = playing.options.canSeek,
                onChange = {
                    dragged = it
                    released = false
                },
                onFinished = {
                    dragged?.let {
                        released = true
                        onSeek(it.toLong())
                    }
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(DateUtils.formatElapsedTime(position / 1000))
                Text(DateUtils.formatElapsedTime(playing.durationMs / 1000))
            }
        }
    }
}

@Composable
private fun PlaybackOptionsRow(playing: NowPlaying, send: (CommandType, Array<out Pair<String, Any>>) -> Unit) {
    val options = playing.options
    val nothing = !options.canSetSpeed && options.shuffle == null && options.repeat == null &&
        options.liked == null && options.custom.isEmpty()
    if (nothing) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.liked?.let { liked ->
            FilterChip(
                selected = liked,
                onClick = { send(CommandType.LIKE, arrayOf("liked" to !liked)) },
                label = { Text(if (liked) "Liked" else "Like") },
            )
        }
        options.shuffle?.let { on ->
            FilterChip(
                selected = on,
                onClick = { send(CommandType.SHUFFLE, arrayOf("on" to !on)) },
                label = { Text("Shuffle") },
            )
        }
        options.repeat?.let { mode ->
            FilterChip(
                selected = mode != RepeatMode.OFF,
                onClick = { send(CommandType.REPEAT, arrayOf("mode" to mode.next().wire)) },
                label = { Text(if (mode == RepeatMode.ONE) "Repeat one" else "Repeat") },
            )
        }
        if (options.canSetSpeed) {
            SpeedChip(playing.speed) { send(CommandType.SPEED, arrayOf("speed" to it.toDouble())) }
        }
        options.custom.forEach { action ->
            AssistChip(
                onClick = { send(CommandType.CUSTOM, arrayOf("id" to action.id)) },
                label = { Text(action.name) },
            )
        }
    }
}

@Composable
private fun SpeedChip(speed: Float, onSet: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = speed != 1f, onClick = { open = true }, label = { Text("Speed ${speedLabel(speed)}") })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SPEEDS.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(speedLabel(choice)) },
                    onClick = {
                        open = false
                        onSet(choice)
                    },
                )
            }
        }
    }
}

private fun speedLabel(speed: Float): String = "%.2f".format(speed).trimEnd('0').trimEnd('.', ',') + "×"

@Composable
private fun ValueSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: String,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val state = remember(range) { SliderState(value, trackRange = range) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onChange,
        onValueChangeFinished = onFinished,
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = label },
    )
}

@Composable
private fun VolumeRow(
    volume: Volume,
    failure: String?,
    onLevel: (Int) -> Unit,
    onStep: (Int) -> Unit,
    onMute: (Boolean) -> Unit,
) {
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
        ValueSlider(
            value = dragged ?: volume.level.toFloat(),
            range = 0f..volume.max.toFloat(),
            label = "Volume",
            onChange = { dragged = it },
            onFinished = {
                val level = dragged?.roundToInt()
                if (level == null || level == volume.level) dragged = null else onLevel(level)
            },
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onStep(-1) }, enabled = volume.level > 0) { Text("−") }
        TextButton(onClick = { onStep(1) }, enabled = volume.level < volume.max) { Text("+") }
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

private fun decodeImage(bytes: ByteArray): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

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
