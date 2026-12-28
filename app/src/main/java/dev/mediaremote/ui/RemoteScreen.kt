package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LeadingIconTab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.runtime.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.data.Battery
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.MediaApp
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.RepeatMode
import dev.mediaremote.data.Volume
import dev.mediaremote.data.appLabel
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

private const val COVER_SHARE = 0.32f
private const val SEEK_STEP_MS = 10_000L
private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

enum class RemoteStart { MEDIA, CAMERA, WATCH }

internal enum class RemoteTab(val label: String, @param:DrawableRes val icon: Int) {
    MEDIA("Media", R.drawable.ic_music),
    CAMERA("Camera", R.drawable.ic_camera),
}

@Composable
fun RemoteScreen(app: App, uid: String, deviceId: String, start: RemoteStart, onRecordings: () -> Unit, onBack: () -> Unit) {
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
            .map { art -> art?.let { it.key to decodeImage(it.jpeg)?.asImageBitmap() } }
            .flowOn(Dispatchers.Default)
            .catch { Log.w("RemoteScreen", "Could not load artwork", it) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val icons by remember(uid, deviceId) {
        app.states.observeIcons(uid, deviceId)
            .map { icons -> icons.mapValues { decodeImage(it.value)?.asImageBitmap() } }
            .flowOn(Dispatchers.Default)
            .catch { Log.w("RemoteScreen", "Could not load app icons", it) }
    }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val showNotification by app.settings.remoteNotification.collectAsStateWithLifecycle(initialValue = null)
    val fade by app.settings.fadeSleepTimer.collectAsStateWithLifecycle(initialValue = true)
    val callDevice by app.settings.callDevice.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(1_000)

    fun send(type: CommandType, payload: Map<String, Any>) {
        val previous = pending
        pending = scope.launch {
            status = null
            status = app.control(uid, deviceId, type, payload) { previous?.cancel() }
        }
    }

    LaunchedEffect(status) { status?.let { app.toasts.problem(it, key = "remote") } }

    var tab by rememberSaveable(deviceId, start) { mutableStateOf(if (start == RemoteStart.MEDIA) RemoteTab.MEDIA else RemoteTab.CAMERA) }
    var watching by remember(deviceId, start) { mutableStateOf(start == RemoteStart.WATCH) }
    val filming = watching && tab == RemoteTab.CAMERA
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
    DisposableEffect(activity, deviceId, hasVolume, filming) {
        activity?.onVolumeKey = if (hasVolume && !filming) ::stepVolume else null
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
        cover = artwork?.takeIf { it.first == state.artworkKey }?.second,
        icons = icons,
        status = status,
        now = now,
        fade = fade,
        pauseOnCall = callDevice == deviceId,
        onBack = onBack,
        tab = tab,
        onTab = { tab = it },
        batteryAlerts = { BatteryToggle(app, deviceId) },
        camera = { CameraSection(app, uid, deviceId, watching, onRecordings) { watching = it } },
        onRename = { app.devices.rename(uid, deviceId, it) },
        onFade = { scope.launch { app.settings.setFadeSleepTimer(it) } },
        onPauseOnCall = { on -> scope.launch { app.settings.setCallDevice(if (on) deviceId else null) } },
        onStepVolume = ::stepVolume,
        send = ::send,
    )
}

@Composable
internal fun RemoteContent(
    device: Device?,
    state: DeviceState,
    cover: ImageBitmap?,
    icons: Map<String, ImageBitmap?>,
    status: String?,
    now: Long,
    fade: Boolean,
    pauseOnCall: Boolean,
    onBack: () -> Unit,
    tab: RemoteTab,
    onTab: (RemoteTab) -> Unit,
    camera: @Composable () -> Unit,
    batteryAlerts: @Composable () -> Unit,
    onRename: (String) -> Unit,
    onFade: (Boolean) -> Unit,
    onPauseOnCall: (Boolean) -> Unit,
    onStepVolume: (Int) -> Unit,
    send: (CommandType, Map<String, Any>) -> Unit,
) {
    val playing = state.nowPlaying
    fun sendToApp(type: CommandType, vararg payload: Pair<String, Any>) =
        send(type, if (playing == null) mapOf(*payload) else mapOf(*payload, "app" to playing.app))

    var options by rememberSaveable { mutableStateOf(false) }
    Screen(
        title = device?.name ?: "Device",
        onBack = onBack,
        scroll = key(tab) { rememberScrollState() },
        subtitle = { if (device != null) Presence(device, state.battery, now) },
        actions = { RoundButton(R.drawable.ic_more, "Options") { options = true } },
        header = { RemoteTabs(tab, onTab) },
    ) {
        if (tab == RemoteTab.CAMERA) return@Screen camera()
        NowPlayingHeader(
            cover = cover,
            title = playing?.let { it.title.ifEmpty { state.appLabel(it.app) } } ?: "Nothing playing",
            artist = playing?.artist.orEmpty(),
        )
        if (state.apps.isNotEmpty()) {
            AppPicker(state.apps, selected = playing?.app, icons) { send(CommandType.SELECT_APP, mapOf("app" to it)) }
        }
        Panel {
            if (playing != null) SeekBar(playing, now, failure = status) { sendToApp(CommandType.SEEK, "positionMs" to it) }
            Transport(playing?.isPlaying == true, ::sendToApp)
            if (playing != null) PlaybackOptionsRow(playing, ::sendToApp)
        }
        state.volume?.let { volume ->
            Panel(padding = PaddingValues(Space.one)) {
                VolumeRow(
                    volume = volume,
                    failure = status,
                    onLevel = { send(CommandType.VOLUME, mapOf("level" to it)) },
                    onStep = onStepVolume,
                    onMute = { send(CommandType.MUTE, mapOf("muted" to it)) },
                )
            }
        }
        Panel(padding = PaddingValues(Space.one)) {
            Row(Modifier.fillMaxWidth()) {
                SleepTimerButton(state, now, fade, onFade, Modifier.weight(1f)) { send(CommandType.SLEEP_TIMER, it) }
                FindButton(state, send, Modifier.weight(1f))
                state.sound?.let { sound ->
                    SpeakButton(Modifier.weight(1f)) { send(CommandType.SPEAK, mapOf("text" to it)) }
                    SoundButton(sound, failure = status, send, Modifier.weight(1f))
                }
            }
        }
    }

    if (!options) return
    Sheet("Options", onClose = { options = false }) {
        if (device != null) RenameButton(device.name, onRename)
        if (state.sound != null) CallToggle(pauseOnCall, onPauseOnCall)
        batteryAlerts()
    }
}

@Composable
private fun Presence(device: Device, battery: Battery?, now: Long) {
    val charge = battery?.let { " · ${it.percent}%" + if (it.charging) " charging" else "" }.orEmpty()
    StatusLine(presenceLabel(device, now) + charge, presenceColor(device, now))
}

@Composable
private fun RemoteTabs(selected: RemoteTab, onSelect: (RemoteTab) -> Unit) = PrimaryTabRow(
    selectedTabIndex = selected.ordinal,
    modifier = Modifier.widthIn(max = MAX_CONTENT_WIDTH),
    containerColor = MaterialTheme.colorScheme.background,
    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
) {
    RemoteTab.entries.forEach { tab ->
        LeadingIconTab(
            selected = tab == selected,
            onClick = { onSelect(tab) },
            text = { Text(tab.label) },
            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NowPlayingHeader(cover: ImageBitmap?, title: String, artist: String) = Column(
    Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val art = Modifier.size(heroHeight(COVER_SHARE)).panel()
    if (cover == null) {
        Box(art, contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_music),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Space.six),
            )
        }
    } else {
        Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = art)
    }
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = Space.two),
    )
    if (artist.isNotEmpty()) {
        Text(
            artist,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Transport(isPlaying: Boolean, send: (CommandType, Array<out Pair<String, Any>>) -> Unit) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
) {
    PlainButton(R.drawable.ic_replay_10, "Back 10 s") { send(CommandType.SEEK, arrayOf("seekMs" to -SEEK_STEP_MS)) }
    PlainButton(R.drawable.ic_previous, "Previous", iconSize = Space.four) { send(CommandType.PREVIOUS, emptyArray()) }
    FilledIconButton(
        onClick = { send(if (isPlaying) CommandType.PAUSE else CommandType.PLAY, emptyArray()) },
        modifier = Modifier.size(80.dp),
    ) {
        Icon(
            painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = if (isPlaying) "Pause" else "Play",
            modifier = Modifier.size(40.dp),
        )
    }
    PlainButton(R.drawable.ic_next, "Next", iconSize = Space.four) { send(CommandType.NEXT, emptyArray()) }
    PlainButton(R.drawable.ic_forward_10, "Forward 10 s") { send(CommandType.SEEK, arrayOf("seekMs" to SEEK_STEP_MS)) }
}

@Composable
private fun AppPicker(
    apps: List<MediaApp>,
    selected: String?,
    icons: Map<String, ImageBitmap?>,
    onSelect: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Space.one),
    ) {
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
private fun SeekBar(playing: NowPlaying, now: Long, failure: String?, onSeek: (Long) -> Unit) {
    if (playing.durationMs <= 0) return
    var dragged by remember(playing.app, playing.title, playing.durationMs) { mutableStateOf<Float?>(null) }
    var released by remember { mutableStateOf(false) }
    LaunchedEffect(playing.updatedAtMs, failure) {
        if (released) dragged = null
        released = false
    }
    val position = dragged?.toLong() ?: playing.positionAt(now)
    Column {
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
            Time(position)
            Time(playing.durationMs)
        }
    }
}

@Composable
internal fun Time(ms: Long) = Text(
    DateUtils.formatElapsedTime(ms / 1000),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun PlaybackOptionsRow(playing: NowPlaying, send: (CommandType, Array<out Pair<String, Any>>) -> Unit) {
    val options = playing.options
    val nothing = !options.canSetSpeed && options.shuffle == null && options.repeat == null &&
        options.liked == null && options.custom.isEmpty()
    if (nothing) return
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.one, Alignment.CenterHorizontally),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        options.shuffle?.let { on ->
            PlainButton(R.drawable.ic_shuffle, if (on) "Turn off shuffle" else "Shuffle", on = on) {
                send(CommandType.SHUFFLE, arrayOf("on" to !on))
            }
        }
        options.liked?.let { liked ->
            PlainButton(if (liked) R.drawable.ic_liked else R.drawable.ic_like, if (liked) "Unlike" else "Like", on = liked) {
                send(CommandType.LIKE, arrayOf("liked" to !liked))
            }
        }
        options.repeat?.let { mode ->
            PlainButton(
                if (mode == RepeatMode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                when (mode) {
                    RepeatMode.OFF -> "Repeat is off"
                    RepeatMode.ALL -> "Repeating all"
                    RepeatMode.ONE -> "Repeating one"
                },
                on = mode != RepeatMode.OFF,
            ) { send(CommandType.REPEAT, arrayOf("mode" to mode.next().wire)) }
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
        FilterChip(
            selected = speed != 1f,
            onClick = { open = true },
            label = { Text(speedLabel(speed)) },
            modifier = Modifier.semantics { contentDescription = "Speed ${speedLabel(speed)}" },
        )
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
internal fun ValueSlider(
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
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlainButton(
            if (volume.muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up,
            if (volume.muted) "Unmute" else "Mute",
        ) { onMute(!volume.muted) }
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
        PlainButton(R.drawable.ic_remove, "Volume down", enabled = volume.level > 0) { onStep(-1) }
        PlainButton(R.drawable.ic_add, "Volume up", enabled = volume.level < volume.max) { onStep(1) }
    }
}

private fun decodeImage(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
