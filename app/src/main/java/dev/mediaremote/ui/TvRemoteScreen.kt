package dev.mediaremote.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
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
        ScreenHeader("TV", onBack)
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ScreenHeader(tv.name, onBack) }
                RenameButton(tv.name, onRename)
            }
            Text(statusLabel(state), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.problem?.let {
            Text(it.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = onRetry) { Text("Try again") }
        }

        KeyButton(R.drawable.ic_power, "Power", connected) { onKey(TvKey.POWER) }
        DirectionPad(connected, onKey)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            KeyButton(R.drawable.ic_back, "Back on TV", connected) { onKey(TvKey.BACK) }
            KeyButton(R.drawable.ic_home, "Home", connected) { onKey(TvKey.HOME) }
            KeyButton(R.drawable.ic_play, "Play or pause", connected) { onKey(TvKey.PLAY_PAUSE) }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KeyButton(R.drawable.ic_volume_off, if (state.volume?.muted == true) "Unmute" else "Mute", connected) {
                onKey(TvKey.MUTE)
            }
            OutlinedButton(onClick = { onKey(TvKey.VOLUME_DOWN) }, enabled = connected) { Text("Vol −") }
            OutlinedButton(onClick = { onKey(TvKey.VOLUME_UP) }, enabled = connected) { Text("Vol +") }
        }
        if (state.canOpenApps) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvApp.entries.forEach { app ->
                    AssistChip(onClick = { onOpenApp(app) }, enabled = connected, label = { Text(app.label) })
                }
            }
        }
        if (state.canType) TextEntry(connected, onText, onKey)
        ForgetButton(tv.name, onForget)
    }
}

private fun statusLabel(state: TvState): String {
    val volume = state.volume?.takeIf { it.max > 0 }?.let {
        if (it.muted) " · Muted" else " · Volume ${it.level} of ${it.max}"
    }.orEmpty()
    return "Same Wi-Fi only · " + when (state.status) {
        TvLinkStatus.CONNECTING -> "Connecting…"
        TvLinkStatus.FAILED -> "Not connected"
        TvLinkStatus.CONNECTED -> (if (state.on) "Connected" else "Connected, TV is in standby") + volume
    }
}

@Composable
private fun DirectionPad(enabled: Boolean, onKey: (TvKey) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KeyButton(R.drawable.ic_up, "Up", enabled) { onKey(TvKey.UP) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KeyButton(R.drawable.ic_left, "Left", enabled) { onKey(TvKey.LEFT) }
            FilledIconButton(onClick = { onKey(TvKey.OK) }, enabled = enabled, modifier = Modifier.size(80.dp)) {
                Text("OK", style = MaterialTheme.typography.titleLarge)
            }
            KeyButton(R.drawable.ic_right, "Right", enabled) { onKey(TvKey.RIGHT) }
        }
        KeyButton(R.drawable.ic_down, "Down", enabled) { onKey(TvKey.DOWN) }
    }
}

@Composable
private fun KeyButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(64.dp)) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun TextEntry(enabled: Boolean, onText: (String) -> Unit, onKey: (TvKey) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Type on the TV") },
            supportingText = { Text("Select a text field on the TV first") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    TextButton(onClick = { asking = true }) { Text("Forget this TV") }
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Forget $name?") },
        text = { Text("You'll need a new code from the TV to pair again.") },
        confirmButton = {
            TextButton(
                onClick = {
                    asking = false
                    onForget()
                },
            ) { Text("Forget") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}
