package dev.mediaremote.camera

import android.util.Log
import com.google.firebase.FirebaseException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.PeerConnection.PeerConnectionState
import java.io.IOException

class CameraViewer(
    private val rtc: Rtc,
    private val cameras: CameraRepository,
    private val uid: String,
    private val deviceId: String,
) {
    val picture = SwitchSink()

    private val statusFlow = MutableStateFlow<String?>(CONNECTING)
    val status: StateFlow<String?> = statusFlow

    suspend fun run(): Nothing {
        while (true) {
            statusFlow.value = CONNECTING
            statusFlow.value = try {
                watch()
            } catch (e: IOException) {
                Log.w("CameraViewer", "Connection failed", e)
                "Could not start the video. Trying again…"
            } catch (e: FirebaseException) {
                Log.w("CameraViewer", "Could not reach the camera", e)
                "Could not reach the camera. Check this device's connection."
            }
            delay(RETRY_MS)
        }
    }

    private suspend fun watch(): String {
        val peer = Peer(rtc.factory, picture)
        var callId: String? = null
        try {
            val id = cameras.call(uid, deviceId, peer.offer())
            callId = id
            val answer = withTimeoutOrNull(ANSWER_MS) { cameras.awaitAnswer(uid, deviceId, id) }
                ?: return "The camera is not answering. Trying again…"
            peer.accept(answer)
            val connected = withTimeoutOrNull(CONNECT_MS) {
                peer.state.first { it == PeerConnectionState.CONNECTED || it == PeerConnectionState.FAILED }
            }
            if (connected != PeerConnectionState.CONNECTED) {
                return "The two networks would not connect directly. Another Wi-Fi or mobile network may work."
            }
            statusFlow.value = null
            peer.awaitLost()
            return "Connection lost. Trying again…"
        } finally {
            callId?.let { cameras.hangUp(uid, deviceId, it) }
            peer.close()
        }
    }

    private companion object {
        const val CONNECTING = "Connecting…"
        const val ANSWER_MS = 15_000L
        const val CONNECT_MS = 20_000L
        const val RETRY_MS = 3_000L
    }
}
