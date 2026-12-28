package dev.mediaremote.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.net.ConnectivityManager
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.camera.CameraStatus
import dev.mediaremote.camera.Recording
import dev.mediaremote.camera.RecordingPlayer
import dev.mediaremote.camera.RecordingsClient
import dev.mediaremote.camera.RemoteVideo
import dev.mediaremote.camera.Save
import dev.mediaremote.camera.SaveState
import dev.mediaremote.camera.SavedRecordings
import dev.mediaremote.camera.without
import dev.mediaremote.service.SaveService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

private const val POSITION_MS = 250L
private const val STALLED_CHECKS = 4
private const val UNDO_MS = 5_000L

@Composable
internal fun RecordingsScreen(app: App, uid: String, deviceId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(uid, deviceId) { RecordingsClient(app.rtc, app.cameras, uid, deviceId) }
    val status by client.status.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var recordings by remember(client) { mutableStateOf<List<Recording>?>(null) }
    var problem by remember(client) { mutableStateOf<String?>(null) }
    LaunchedEffect(client, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.run() } }
    LaunchedEffect(client, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                client.status.first { it == null }
                try {
                    recordings = client.list()
                    problem = null
                    break
                } catch (e: IOException) {
                    problem = "Could not load the recordings: ${e.message}"
                }
            }
        }
    }

    val saves by app.saves.collectAsStateWithLifecycle()
    val saved = remember { SavedRecordings(context) }
    var here by remember { mutableStateOf(emptySet<Pair<String, Long>>()) }
    LaunchedEffect(saves.size) { here = saved.list() }

    var playing by rememberSaveable(deviceId) { mutableStateOf<Long?>(null) }
    val camera by remember(uid, deviceId) {
        app.cameras.observe(uid, deviceId).catch { Log.w("RecordingsScreen", "Could not load the camera", it) }
    }.collectAsStateWithLifecycle(initialValue = CameraStatus())
    var undoable by remember(client) { mutableStateOf(emptySet<Long>()) }
    var deleted by remember(client) { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(undoable) {
        if (undoable.isEmpty()) return@LaunchedEffect
        delay(UNDO_MS)
        val going = undoable
        deleted = deleted + going
        scope.launch {
            try {
                going.forEach { client.delete(it) }
            } catch (e: IOException) {
                Log.w("RecordingsScreen", "Could not delete", e)
                deleted = deleted - going
                problem = "Could not delete from the camera device. Try again."
            }
        }
        undoable = emptySet()
    }
    LifecycleStartEffect(client) {
        onStopOrDispose {
            val going = undoable
            if (going.isEmpty()) return@onStopOrDispose
            deleted = deleted + going
            undoable = emptySet()
            app.scope.launch { RecordingsClient(app.rtc, app.cameras, uid, deviceId).connectAndDelete(going) }
        }
    }
    var asking by remember { mutableStateOf<Recording?>(null) }
    val scroll = rememberScrollState()

    fun save(recording: Recording) = SaveService.save(app, deviceId, recording)

    val list = recordings?.filter { it.id !in deleted }
    Screen(
        title = "Recordings",
        onBack = onBack,
        scroll = scroll,
        overlay = { UndoBar(undoable.size, Modifier.align(Alignment.BottomCenter)) { undoable = emptySet() } },
    ) {
        list?.firstOrNull { it.id == playing }?.let { recording ->
            Player(client, recording, status) { playing = null }
        }
        when {
            list == null -> GlassPanel { Text(status ?: "Loading…", style = MaterialTheme.typography.bodyLarge) }
            list.isEmpty() -> GlassPanel {
                Text("No recordings yet", style = MaterialTheme.typography.titleMedium)
                Note("Tap Record while the camera is on. A recording appears here once it has finished.")
            }
            status != null -> Note(status.orEmpty())
        }
        problem?.let { Problem(it) }
        if (!list.isNullOrEmpty()) Column {
            list.forEach { recording ->
                val save = saves.firstOrNull { it.isFor(deviceId, recording.id) }
                val isHere = recording.name to recording.bytes in here
                val canDelete = camera.canDeleteRecordings && save?.isActive != true
                key(recording.id) {
                    SlideToDelete(
                        visible = recording.id !in undoable,
                        enabled = canDelete,
                        onDelete = {
                            if (playing == recording.id) playing = null
                            problem = null
                            undoable = undoable + recording.id
                        },
                    ) { slideAway ->
                        GlassRow(
                            icon = if (recording.id == playing) R.drawable.ic_sound else R.drawable.ic_play,
                            title = started(recording),
                            body = details(recording, save, isHere),
                            trailing = {
                                Row {
                                    SaveButton(
                                        save, isHere,
                                        onSave = { if (isMetered(context)) asking = recording else save(recording) },
                                        onCancel = { app.saves.update { all -> all.without(it) } },
                                    )
                                    if (canDelete) PlainButton(R.drawable.ic_delete, "Delete from the camera device", onClick = slideAway)
                                }
                            },
                        ) {
                            playing = recording.id
                            scope.launch { scroll.animateScrollTo(0) }
                        }
                    }
                }
            }
        }
        if (!list.isNullOrEmpty()) {
            Note("The recording being made now is listed after it finishes. Saved recordings are in Downloads.")
            if (camera.canDeleteRecordings) Note("Slide a recording left to delete it from the camera device. Copies in Downloads stay.")
        }
    }

    asking?.let { recording ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Save over mobile data?") },
            text = { Text("This uses about ${Formatter.formatShortFileSize(context, recording.bytes)}.") },
            confirmButton = {
                TextButton(onClick = {
                    asking = null
                    save(recording)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Not now") } },
        )
    }
}

@Composable
private fun UndoBar(count: Int, modifier: Modifier, onUndo: () -> Unit) {
    var shown by remember { mutableIntStateOf(count) }
    if (count > 0) shown = count
    AnimatedVisibility(
        count > 0,
        modifier.safeDrawingPadding().padding(Space.two).widthIn(max = MAX_CONTENT_WIDTH),
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Ink).glass(layer = Glass.CONTROL)
                .padding(start = Space.two, end = Space.one).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (shown == 1) "Recording deleted" else "$shown recordings deleted",
                Modifier.weight(1f).padding(vertical = Space.two),
                style = MaterialTheme.typography.bodyLarge,
            )
            TextButton(onClick = onUndo) { Text("Undo") }
        }
    }
}

@Composable
private fun started(recording: Recording): String = DateUtils.formatDateTime(
    LocalContext.current,
    recording.startedAtMs,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
)

@Composable
private fun details(recording: Recording, save: Save?, isHere: Boolean): String {
    val size = Formatter.formatShortFileSize(LocalContext.current, recording.bytes)
    val length = DateUtils.formatElapsedTime(recording.durationMs / 1000)
    return when {
        save?.state == SaveState.SAVING -> "Saving ${save.percent}% of $size"
        save?.state == SaveState.WAITING -> "Waiting to save"
        save?.state == SaveState.NO_ROOM -> "Not saved: storage on this device is almost full"
        save?.state == SaveState.FAILED -> "Could not save. Tap save to try again."
        isHere -> "$length · $size · In Downloads"
        else -> "$length · $size"
    }
}

@Composable
private fun SaveButton(save: Save?, isHere: Boolean, onSave: () -> Unit, onCancel: (Save) -> Unit) = when {
    save != null && save.isActive -> PlainButton(R.drawable.ic_close, "Cancel saving") { onCancel(save) }
    isHere -> PlainButton(R.drawable.ic_check, "Saved in Downloads", enabled = false) {}
    else -> PlainButton(R.drawable.ic_save, "Save to Downloads", onClick = onSave)
}

private fun isMetered(context: Context): Boolean =
    context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

@Composable
private fun Player(client: RecordingsClient, recording: Recording, status: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    var position by rememberSaveable(recording.id) { mutableLongStateOf(0L) }
    var attempt by remember(recording.id) { mutableIntStateOf(0) }
    val player = remember(client, recording.id, attempt) {
        RecordingPlayer(
            RemoteVideo(recording.bytes) { from, length -> client.read(recording.id, from, length) },
            startAtMs = position,
        )
    }
    val state by player.state.collectAsStateWithLifecycle()
    var stalled by remember(player) { mutableStateOf(false) }
    var dragged by remember(player) { mutableStateOf<Float?>(null) }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleStartEffect(player) { onStopOrDispose { player.play(false) } }
    LaunchedEffect(player, state.ready) {
        var same = 0
        while (state.ready) {
            val current = player.positionMs
            same = if (player.state.value.playing && current == position) same + 1 else 0
            stalled = same >= STALLED_CHECKS
            position = current
            delay(POSITION_MS)
        }
    }
    val window = LocalActivity.current?.window
    DisposableEffect(window, state.playing) {
        if (state.playing) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    GlassPanel {
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.medium).background(Ink),
            contentAlignment = Alignment.Center,
        ) {
            Picture(player, Modifier.aspectRatio(state.aspect, matchHeightConstraintsFirst = state.aspect < 4f / 3f))
            val message = when {
                state.failed -> "Could not play this recording"
                !state.ready || stalled -> status ?: "Loading…"
                else -> null
            }
            if (message != null) {
                Badge(
                    message,
                    MaterialTheme.colorScheme.tertiary,
                    Modifier.align(Alignment.TopStart).padding(Space.one),
                )
            }
            GlassButton(
                R.drawable.ic_close,
                "Close the video",
                Modifier.align(Alignment.TopEnd).padding(Space.one),
                onClick = onClose,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.one),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(
                if (state.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (state.playing) "Pause" else "Play",
                enabled = state.ready || state.failed,
            ) { if (state.failed) attempt++ else player.play(!state.playing) }
            ValueSlider(
                value = dragged ?: position.toFloat(),
                range = 0f..state.durationMs.coerceAtLeast(1).toFloat(),
                label = "Position",
                enabled = state.ready,
                onChange = { dragged = it },
                onFinished = {
                    dragged?.let {
                        position = it.toLong()
                        player.seekTo(position)
                    }
                    dragged = null
                },
                modifier = Modifier.weight(1f),
            )
            Time(dragged?.toLong() ?: position)
        }
        if (remember(recording.id) { isMetered(context) }) Note("Playing uses mobile data.")
    }
}

@Composable
private fun Picture(player: RecordingPlayer, modifier: Modifier) = AndroidView(
    factory = { TextureView(it) },
    update = { view ->
        if (view.tag === player) return@AndroidView
        view.tag = player
        view.surfaceTexture?.let { player.show(Surface(it)) }
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = player.show(Surface(texture))
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
    },
    modifier = modifier.fillMaxSize(),
)
