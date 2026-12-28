package dev.mediaremote.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.tv.PairedTv
import dev.mediaremote.tv.TvApp
import dev.mediaremote.tv.TvKey
import dev.mediaremote.tv.TvLinkStatus
import dev.mediaremote.tv.TvRepository
import dev.mediaremote.tv.TvSession
import dev.mediaremote.tv.TvState
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
fun TvRemoteScreen(tvs: TvRepository, tvId: String, onBack: () -> Unit) {
    val paired by tvs.paired.collectAsStateWithLifecycle(initialValue = null)
    val tv = paired?.firstOrNull { it.id == tvId }
    val scope = rememberCoroutineScope()
    if (tv == null) {
        Screen("TV", onBack) {}
        return
    }

    val session = remember(tvId) { TvSession(tvs, tv) }
    val state by session.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(session, attempt) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { session.run() } }

    val activity = LocalActivity.current as? MainActivity
    DisposableEffect(activity, session) {
        activity?.onVolumeKey = { steps ->
            repeat(abs(steps)) { session.press(if (steps > 0) TvKey.VOLUME_UP else TvKey.VOLUME_DOWN) }
        }
        onDispose { activity?.onVolumeKey = null }
    }

    TvRemoteContent(
        tv = tv,
        state = state,
        onBack = onBack,
        onRename = { scope.launch { tvs.rename(tvId, it) } },
        onForget = {
            scope.launch {
                tvs.forget(tvId)
                onBack()
            }
        },
        onRetry = { attempt++ },
        onKey = { session.press(it) },
        onText = { session.type(it) },
        onOpenApp = { session.open(it) },
    )
}

@Composable
internal fun TvRemoteContent(
    tv: PairedTv,
    state: TvState,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onForget: () -> Unit,
    onRetry: () -> Unit,
    onKey: (TvKey) -> Unit,
    onText: (String) -> Unit,
    onOpenApp: (TvApp) -> Unit,
) {
    val connected = state.status == TvLinkStatus.CONNECTED
    var options by rememberSaveable { mutableStateOf(false) }
    Screen(
        title = tv.name,
        onBack = onBack,
        subtitle = { StatusLine(statusLabel(state), statusColor(state)) },
        actions = {
            KeyButton(R.drawable.ic_power, "Power", connected) { onKey(TvKey.POWER) }
            GlassButton(R.drawable.ic_more, "Options") { options = true }
        },
    ) {
        state.problem?.let {
            GlassPanel {
                Problem(it.message)
                OutlinedButton(onClick = onRetry) { Text("Try again") }
            }
        }
        DirectionPad(connected, Modifier.align(Alignment.CenterHorizontally), onKey)
        GlassPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                KeyButton(R.drawable.ic_back, "Back on TV", connected) { onKey(TvKey.BACK) }
                KeyButton(R.drawable.ic_home, "Home", connected) { onKey(TvKey.HOME) }
                KeyButton(R.drawable.ic_play, "Play or pause", connected) { onKey(TvKey.PLAY_PAUSE) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                KeyButton(R.drawable.ic_remove, "Volume down", connected) { onKey(TvKey.VOLUME_DOWN) }
                KeyButton(R.drawable.ic_volume_off, if (state.volume?.muted == true) "Unmute" else "Mute", connected) {
                    onKey(TvKey.MUTE)
                }
                KeyButton(R.drawable.ic_add, "Volume up", connected) { onKey(TvKey.VOLUME_UP) }
            }
        }
        if (state.canOpenApps) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.one)) {
                TvApp.entries.forEach { app ->
                    AssistChip(onClick = { onOpenApp(app) }, enabled = connected, label = { Text(app.label) })
                }
            }
        }
        if (state.canType) TextEntry(connected, onText, onKey)
    }
    if (!options) return
    Sheet("Options", onClose = { options = false }) {
        RenameButton(tv.name, onRename)
        ForgetButton(tv.name, onForget)
    }
}

@Composable
private fun statusColor(state: TvState): Color = when (state.status) {
    TvLinkStatus.CONNECTED -> MaterialTheme.colorScheme.primary
    TvLinkStatus.CONNECTING -> MaterialTheme.colorScheme.tertiary
    TvLinkStatus.FAILED -> MaterialTheme.colorScheme.outline
}

private fun statusLabel(state: TvState): String {
    val volume = state.volume?.takeIf { it.max > 0 }?.let {
        if (it.muted) " · Muted" else " · Volume ${it.level}"
    }.orEmpty()
    return when (state.status) {
        TvLinkStatus.CONNECTING -> "Connecting…"
        TvLinkStatus.FAILED -> "Not connected"
        TvLinkStatus.CONNECTED -> (if (state.on) "Connected" else "Standby") + volume
    }
}

@Composable
private fun DirectionPad(enabled: Boolean, modifier: Modifier, onKey: (TvKey) -> Unit) =
    Box(modifier.size(288.dp).glass(CircleShape), contentAlignment = Alignment.Center) {
        PadKey(R.drawable.ic_up, "Up", enabled, Alignment.TopCenter) { onKey(TvKey.UP) }
        PadKey(R.drawable.ic_left, "Left", enabled, Alignment.CenterStart) { onKey(TvKey.LEFT) }
        FilledIconButton(onClick = { onKey(TvKey.OK) }, enabled = enabled, modifier = Modifier.size(96.dp)) {
            Text("OK", style = MaterialTheme.typography.titleLarge)
        }
        PadKey(R.drawable.ic_right, "Right", enabled, Alignment.CenterEnd) { onKey(TvKey.RIGHT) }
        PadKey(R.drawable.ic_down, "Down", enabled, Alignment.BottomCenter) { onKey(TvKey.DOWN) }
    }

@Composable
private fun BoxScope.PadKey(
    @DrawableRes icon: Int,
    label: String,
    enabled: Boolean,
    side: Alignment,
    onClick: () -> Unit,
) = Box(
    Modifier.align(side).size(96.dp).clip(CircleShape).alpha(if (enabled) 1f else 0.4f)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(Space.four)) }

@Composable
private fun KeyButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) =
    GlassButton(icon, label, enabled = enabled, onClick = onClick)

@Composable
private fun TextEntry(enabled: Boolean, onText: (String) -> Unit, onKey: (TvKey) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.one)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Type on the TV") },
            supportingText = { Text("Select a text field on the TV first") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.one)) {
            OutlinedButton(
                onClick = {
                    onText(text)
                    text = ""
                },
                enabled = enabled && text.isNotEmpty(),
            ) { Text("Send") }
            OutlinedButton(onClick = { onKey(TvKey.DELETE) }, enabled = enabled) { Text("Delete") }
            OutlinedButton(onClick = { onKey(TvKey.ENTER) }, enabled = enabled) { Text("Enter") }
        }
    }
}

@Composable
private fun ForgetButton(name: String, onForget: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    GlassRow(R.drawable.ic_delete, "Forget this TV", null) { asking = true }
    if (!asking) return
    Confirm(
        title = "Forget $name?",
        body = "You'll need a new code from the TV to pair again.",
        action = "Forget",
        onDismiss = { asking = false },
        onConfirm = onForget,
    )
}
