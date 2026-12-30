package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.Battery
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.LOW_BATTERY_PERCENT
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.ThemeMode
import dev.mediaremote.data.appLabel
import dev.mediaremote.data.positionAt
import dev.mediaremote.executor.BatteryMonitor
import dev.mediaremote.remote.pauseEverywhere
import dev.mediaremote.remote.playingLabel
import kotlinx.coroutines.launch

private val TWO_COLUMNS_FROM = 900.dp
private val WIDE_CONTENT = 1120.dp
private val CARDS_SIDE_BY_SIDE_FROM = 600.dp
private val LowBattery = Color(0xFFFFB4A2)

@Composable
internal fun DashboardScreen(
    app: App,
    uid: String,
    overview: Overview,
    onDevices: () -> Unit,
    onOpen: (String, RemoteStart) -> Unit,
) {
    val wide = windowWidth() >= TWO_COLUMNS_FROM
    Screen(
        title = null,
        onBack = null,
        maxWidth = if (wide) WIDE_CONTENT else MAX_CONTENT_WIDTH,
        subtitle = { Text("FARHAND / OVERVIEW", style = Tag, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        actions = { ThemeButton(app) },
    ) {
        TwoTone("Home", "overview")
        overview.error?.let { Problem(it) }
        val others = overview.others ?: return@Screen
        if (others.isEmpty()) {
            Panel { Text("Sign in to Farhand on another device and let it be controlled. It shows up here.") }
            return@Screen
        }
        Pills(overview, others)
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.two)) {
                Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(Space.two)) {
                    Cards(overview, others, onDevices, onOpen)
                    Devices(overview, others, onOpen)
                }
                Column(Modifier.weight(2f)) { Playing(app, uid, overview, onOpen) }
            }
        } else {
            Cards(overview, others, onDevices, onOpen)
            Playing(app, uid, overview, onOpen)
            Devices(overview, others, onOpen)
        }
    }
}

@Composable
internal fun TwoTone(first: String, second: String) = Text(
    buildAnnotatedString {
        append("$first ")
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.outline)) { append(second) }
    },
    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-1.8).sp),
    modifier = Modifier.semantics { heading() },
)

@Composable
internal fun ThemeButton(app: App) {
    val dark = wantsDark(app.settings) ?: return
    val switch = rememberThemeSwitch(app)
    RoundButton(
        if (dark) R.drawable.ic_light_mode else R.drawable.ic_dark_mode,
        if (dark) "Switch to light mode" else "Switch to dark mode",
        switch.place,
    ) { switch.set(if (dark) ThemeMode.LIGHT else ThemeMode.DARK) }
}

@Composable
private fun Pills(overview: Overview, others: List<Device>) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Space.one),
) {
    val live = others.mapNotNull { overview.cameras[it.id] }.filter { it.isLive(overview.now) }
    Pill(R.drawable.ic_play, "Playing", overview.playing.size, Modifier.weight(1f))
    Pill(R.drawable.ic_camera, "Cameras", live.size, Modifier.weight(1f))
    Pill(R.drawable.ic_record, "Rec", live.count { it.recording }, Modifier.weight(1f))
}

@Composable
private fun Pill(@DrawableRes icon: Int, label: String, count: Int, modifier: Modifier) = Row(
    modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(Space.half)
        .semantics(mergeDescendants = true) { },
    horizontalArrangement = Arrangement.spacedBy(Space.one),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp)) }
    Column(Modifier.weight(1f)) {
        Text(
            label.uppercase(),
            style = Tag.copy(fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text("$count", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun Cards(
    overview: Overview,
    others: List<Device>,
    onDevices: () -> Unit,
    onOpen: (String, RemoteStart) -> Unit,
) {
    val sideBySide = windowWidth() >= CARDS_SIDE_BY_SIDE_FROM
    if (sideBySide) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.one)) {
            OnlineCard(overview, others, Modifier.weight(1f).fillMaxHeight(), onDevices)
            BatteryCard(overview, others, Modifier.weight(1f).fillMaxHeight(), onDevices, onOpen)
        }
    } else {
        OnlineCard(overview, others, Modifier.fillMaxWidth(), onDevices)
        BatteryCard(overview, others, Modifier.fillMaxWidth(), onDevices, onOpen)
    }
}

@Composable
private fun OnlineCard(overview: Overview, others: List<Device>, modifier: Modifier, onDevices: () -> Unit) {
    val (here, away) = others.partition(overview::isReachable)
    GlowCard(
        glow = Glow.EMBER,
        title = "Devices online",
        tag = if (away.isEmpty()) "All online" else "${away.size} away",
        value = "${here.size}",
        unit = "/ ${others.size}",
        note = if (away.isEmpty()) "Everything is reachable" else away.joinToString { it.name },
        modifier = modifier,
        onClick = onDevices,
    ) { Segments(here.size, others.size) }
}

@Composable
private fun BatteryCard(
    overview: Overview,
    others: List<Device>,
    modifier: Modifier,
    onDevices: () -> Unit,
    onOpen: (String, RemoteStart) -> Unit,
) = GlowPanel(Glow.DEEP, "Battery", modifier) {
    overview.thisDevice?.let { BatteryRow(it.name, "This device", rememberBattery(), onDevices) }
    others.forEach { device ->
        val note = if (overview.isReachable(device)) null else presenceLabel(device, overview.now)
        BatteryRow(device.name, note, overview.battery(device)) { onOpen(device.id, overview.startFor(device)) }
    }
}

@Composable
private fun BatteryRow(name: String, note: String?, battery: Battery?, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = Space.two, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.one), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val status = when {
                battery == null -> null
                battery.charging -> "Charging"
                battery.isLow -> "Low"
                else -> null
            }
            val body = listOfNotNull(note, status).joinToString(" · ")
            if (body.isNotEmpty()) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
            }
        }
        Text(
            battery?.let { "${it.percent}%" } ?: "–",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
            color = Color.White,
            modifier = if (battery == null) Modifier.semantics { contentDescription = "No battery reading" } else Modifier,
        )
    }
    Meter(
        (battery?.percent ?: 0) / 100f,
        if (battery?.isLow == true) LowBattery else Color.White,
        Color.White.copy(alpha = 0.3f),
    )
}

@Composable
private fun rememberBattery(): Battery? {
    val context = LocalContext.current
    val battery = remember { mutableStateOf<Battery?>(null) }
    LifecycleStartEffect(Unit) {
        lateinit var monitor: BatteryMonitor
        monitor = BatteryMonitor(context.applicationContext) { battery.value = monitor.current }
        monitor.start()
        onStopOrDispose { monitor.stop() }
    }
    return battery.value
}

private val Battery.isLow: Boolean get() = percent <= LOW_BATTERY_PERCENT && !charging

private fun Overview.startFor(device: Device): RemoteStart {
    val filming = cameras[device.id]?.isLive(now) == true
    return if (filming || !isOnline(device)) RemoteStart.CAMERA else RemoteStart.MEDIA
}

@Composable
private fun Group(
    title: String,
    subtitle: String,
    action: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceVariant).padding(Space.one),
    verticalArrangement = Arrangement.spacedBy(Space.one),
) {
    Row(
        Modifier.fillMaxWidth().padding(start = Space.two, top = Space.one, bottom = Space.half),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }
    content()
}

@Composable
private fun Item(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
    below: @Composable () -> Unit = {},
) = Row(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(20.dp),
        )
    }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        below()
    }
    trailing()
}

@Composable
private fun Playing(app: App, uid: String, overview: Overview, onOpen: (String, RemoteStart) -> Unit) = Group(
    title = "Now playing",
    subtitle = if (overview.playing.isEmpty()) "Nothing is playing" else "On ${overview.playing.joinToString { it.name }}",
    action = { if (overview.playing.isNotEmpty()) PauseAllButton(app, uid, overview) },
) {
    overview.online.forEach { device ->
        val state = overview.states[device.id] ?: return@forEach
        val playing = state.nowPlaying ?: return@forEach
        PlayingItem(app, uid, device, state, playing) { onOpen(device.id, RemoteStart.MEDIA) }
    }
}

@Composable
private fun PlayingItem(app: App, uid: String, device: Device, state: DeviceState, playing: NowPlaying, onClick: () -> Unit) {
    val now = rememberNow(1_000)
    Item(
        icon = R.drawable.ic_music,
        title = playing.title.ifEmpty { state.appLabel(playing.app) },
        body = listOf(playing.artist, device.name).filter { it.isNotEmpty() }.joinToString(" · "),
        onClick = onClick,
        trailing = { PlayPauseButton(app, uid, device, playing) },
    ) {
        if (playing.durationMs <= 0) return@Item
        Meter(
            playing.positionAt(now) / playing.durationMs.toFloat(),
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            Modifier.padding(top = Space.one),
        )
    }
}

@Composable
private fun Devices(overview: Overview, others: List<Device>, onOpen: (String, RemoteStart) -> Unit) =
    Group("Devices", "Live activity") {
        others.forEach { device -> DeviceItem(overview, device) { onOpen(device.id, overview.startFor(device)) } }
    }

@Composable
private fun DeviceItem(overview: Overview, device: Device, onClick: () -> Unit) {
    val camera = overview.cameras[device.id]
    val live = camera?.isLive(overview.now) == true
    val state = overview.states[device.id]?.takeIf { overview.isOnline(device) }
    Item(
        icon = when {
            live -> R.drawable.ic_camera
            device.type == "tablet" -> R.drawable.ic_tablet
            else -> R.drawable.ic_phone
        },
        title = device.name,
        body = when {
            live -> if (camera.recording) "Camera is recording" else "Camera is on"
            state?.nowPlaying != null -> state.playingLabel().orEmpty()
            camera?.isReady(overview.now) == true -> "Camera ready"
            else -> presenceLabel(device, overview.now)
        },
        onClick = onClick,
        trailing = {
            Icon(
                painterResource(R.drawable.ic_chevron),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
        },
    )
}

@Composable
private fun PauseAllButton(app: App, uid: String, overview: Overview) {
    val scope = rememberCoroutineScope()
    var pausing by remember { mutableStateOf(false) }
    TextButton(
        enabled = !pausing,
        onClick = {
            pausing = true
            scope.launch {
                app.pauseEverywhere(uid, overview.playing)?.let { app.toasts.problem(it) }
                pausing = false
            }
        },
    ) { Text("Pause all") }
}
