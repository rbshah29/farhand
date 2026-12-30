package dev.mediaremote.camera

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

class RecordingsClient(
    private val rtc: Rtc,
    private val cameras: CameraRepository,
    private val relay: RelayRepository,
    private val uid: String,
    private val deviceId: String,
    private val patienceMs: Long = PATIENCE_MS,
) {
    private val statusFlow = MutableStateFlow<String?>(CONNECTING)
    val status: StateFlow<String?> = statusFlow
    private val link = MutableStateFlow<RecordingLink?>(null)

    suspend fun run(): Nothing = keepConnected(statusFlow) {
        val peer = Peer(rtc.factory, relay = relay.servers(uid))
        try {
            val wire = peer.openWire()
            cameras.dial(uid, deviceId, Line.RECORDINGS, peer, peer.offer(media = false)) {
                if (wire.awaitOpen(OPEN_MS)) use(peer, RecordingLink(wire))
            }
        } finally {
            link.value = null
            peer.close()
        }
    }

    suspend fun list(): List<Recording> = persist { it.list() }

    suspend fun read(recording: Long, from: Long, length: Int): ByteArray = persist { it.read(recording, from, length) }

    suspend fun delete(recording: Long): Unit = persist { it.delete(recording) }

    suspend fun connectAndDelete(recordings: Set<Long>): Unit = coroutineScope {
        val connection = launch { run() }
        try {
            recordings.forEach { delete(it) }
        } catch (e: IOException) {
            Log.w("RecordingsClient", "Could not delete", e)
        }
        connection.cancel()
    }

    private suspend fun use(peer: Peer, current: RecordingLink) = coroutineScope {
        val receiving = launch(Dispatchers.Default) { current.receive() }
        val lost = launch { peer.awaitLost() }
        link.value = current
        statusFlow.value = null
        select {
            receiving.onJoin {}
            lost.onJoin {}
        }
        coroutineContext.cancelChildren()
    }

    private suspend fun <T : Any> persist(ask: suspend (RecordingLink) -> T): T = withTimeoutOrNull(patienceMs) {
        var answer: T? = null
        while (answer == null) {
            val current = link.filterNotNull().first()
            answer = try {
                ask(current)
            } catch (e: RecordingGoneException) {
                throw e
            } catch (_: IOException) {
                withTimeoutOrNull(RELINK_MS) { link.first { it !== current } }
                null
            }
        }
        answer
    } ?: throw IOException("Could not reach the camera")

    private companion object {
        const val PATIENCE_MS = 60_000L
        const val OPEN_MS = 10_000L
        const val RELINK_MS = 1_000L
    }
}
