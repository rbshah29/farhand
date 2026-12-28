package dev.mediaremote.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.mediaremote.R
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.RingerMode
import dev.mediaremote.data.Sound
import dev.mediaremote.data.minutesUntil
import dev.mediaremote.util.Permissions
import kotlin.math.roundToInt

private val SLEEP_MINUTES = listOf(5, 15, 30, 45, 60, 90)
private const val MAX_SPOKEN_LENGTH = 300
private const val MAX_FIND_MESSAGE_LENGTH = 120

@Composable
internal fun SoundButton(
    sound: Sound,
    failure: String?,
    send: (CommandType, Map<String, Any>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Action(R.drawable.ic_sound, sound.mode.label, modifier) { open = true }
    if (open) Sheet("Sound", onClose = { open = false }) { SoundPanel(sound, failure, send) }
}

@Composable
internal fun SpeakButton(modifier: Modifier = Modifier, onSpeak: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Action(R.drawable.ic_speak, "Speak", modifier) { open = true }
    if (open) Sheet("Say it out loud", onClose = { open = false }) { SpeakRow(onSpeak) }
}

@Composable
private fun SoundPanel(sound: Sound, failure: String?, send: (CommandType, Map<String, Any>) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(sound, failure) { dragged = null }
    val max = sound.alarm.max.coerceAtLeast(2).toFloat()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.two)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.two), verticalAlignment = Alignment.CenterVertically) {
            Text("Alarm")
            ValueSlider(
                value = dragged ?: sound.alarm.level.toFloat().coerceIn(1f, max),
                range = 1f..max,
                label = "Alarm volume",
                onChange = { dragged = it },
                onFinished = {
                    val level = dragged?.roundToInt()
                    if (level == null || level == sound.alarm.level) {
                        dragged = null
                    } else {
                        send(CommandType.ALARM_VOLUME, mapOf("level" to level))
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.one)) {
            RingerMode.entries.filter { it != RingerMode.VIBRATE || sound.canVibrate }.forEach { mode ->
                FilterChip(
                    selected = mode == sound.mode,
                    onClick = { if (mode != sound.mode) send(CommandType.RINGER_MODE, mapOf("mode" to mode.wire)) },
                    label = { Text(mode.label) },
                )
            }
        }
    }
}

@Composable
private fun SpeakRow(onSpeak: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.one),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(MAX_SPOKEN_LENGTH) },
            placeholder = { Text("Dinner is ready") },
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { onSpeak(text.trim()) }, enabled = text.isNotBlank()) { Text("Speak") }
    }
}

@Composable
internal fun SleepTimerButton(
    state: DeviceState,
    now: Long,
    fade: Boolean,
    onFade: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onSet: (Map<String, Any>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val sleepAt = state.sleepAtMs
    fun choose(vararg payload: Pair<String, Any>) {
        open = false
        onSet(mapOf(*payload))
    }
    Box(modifier) {
        Action(
            R.drawable.ic_sleep,
            when {
                sleepAt == null -> "Sleep"
                state.sleepAtTrackEnd -> "At the end"
                else -> "${minutesUntil(sleepAt, now)} min"
            },
            Modifier.fillMaxWidth(),
            on = (sleepAt != null).takeIf { it },
        ) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (state.sound != null) {
                DropdownMenuItem(
                    text = { Text("Fade out over the last minute") },
                    trailingIcon = { Checkbox(checked = fade, onCheckedChange = null) },
                    onClick = { onFade(!fade) },
                )
                state.nowPlaying?.takeIf { it.durationMs > 0 }?.let { playing ->
                    DropdownMenuItem(
                        text = { Text("When this ends") },
                        onClick = { choose("trackEnd" to true, "fade" to fade, "app" to playing.app) },
                    )
                }
            }
            SLEEP_MINUTES.forEach { minutes ->
                DropdownMenuItem(
                    text = { Text("$minutes minutes") },
                    onClick = { choose("minutes" to minutes, "fade" to fade) },
                )
            }
            if (sleepAt != null) {
                DropdownMenuItem(text = { Text("Cancel timer") }, onClick = { choose("minutes" to 0) })
            }
        }
    }
}

@Composable
internal fun FindButton(state: DeviceState, send: (CommandType, Map<String, Any>) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var flash by rememberSaveable { mutableStateOf(true) }
    Action(R.drawable.ic_find, if (state.ringing) "Stop" else "Find", modifier, on = state.ringing.takeIf { it }) {
        when {
            state.ringing -> send(CommandType.STOP_RING, emptyMap())
            state.sound == null -> send(CommandType.RING, emptyMap())
            else -> open = true
        }
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Find device") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.one)) {
                Text("Rings at full volume for up to a minute.")
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it.take(MAX_FIND_MESSAGE_LENGTH) },
                    label = { Text("Message to show (optional)") },
                )
                if (state.canFlash) ToggleRow("Blink the flashlight", null, flash, enabled = true) { flash = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    open = false
                    send(CommandType.RING, mapOf("flash" to (flash && state.canFlash), "message" to message))
                },
            ) { Text("Ring") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun CallToggle(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        if (granted) onChange(true)
    }
    ToggleRow(
        title = "Pause it while I'm on a call",
        body = if (refused) {
            "Farhand needs the Phone permission for this. Allow it in Android's app settings."
        } else {
            "Phone calls only, not apps like WhatsApp."
        },
        checked = enabled && Permissions.canSeeCalls(context),
        enabled = true,
    ) { on -> if (on && !Permissions.canSeeCalls(context)) ask.launch(Manifest.permission.READ_PHONE_STATE) else onChange(on) }
}
