package dev.mediaremote.camera

import android.util.Log
import com.google.firebase.FirebaseException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.PeerConnection.PeerConnectionState
import java.io.IOException

const val CONNECTING = "Connecting…"
private const val ANSWER_MS = 15_000L
private const val CONNECT_MS = 20_000L
private const val RETRY_MS = 3_000L

suspend fun keepConnected(status: MutableStateFlow<String?>, connect: suspend () -> String): Nothing {
    while (true) {
        status.value = CONNECTING
        status.value = try {
            connect()
        } catch (e: IOException) {
            Log.w("Dial", "Connection failed", e)
            "Could not connect. Trying again…"
        } catch (e: FirebaseException) {
            Log.w("Dial", "Could not reach the camera", e)
            "Could not reach the camera. Check this device's connection."
        }
        delay(RETRY_MS)
    }
}

suspend fun CameraRepository.dial(
    uid: String,
    deviceId: String,
    line: Line,
    peer: Peer,
    offer: String,
    onConnected: suspend () -> Unit,
): String {
    var callId: String? = null
    try {
        val id = call(uid, deviceId, line, offer)
        callId = id
        val answer = withTimeoutOrNull(ANSWER_MS) { awaitAnswer(uid, deviceId, line, id) }
            ?: return "The camera is not answering. Trying again…"
        peer.accept(answer)
        val connected = withTimeoutOrNull(CONNECT_MS) {
            peer.state.first { it == PeerConnectionState.CONNECTED || it == PeerConnectionState.FAILED }
        }
        if (connected != PeerConnectionState.CONNECTED) {
            return if (peer.hasRelay) {
                "Could not connect. Trying again…"
            } else {
                "The two networks would not connect directly. Turn on \"Watch from any network\" in Settings."
            }
        }
        onConnected()
        return "Connection lost. Trying again…"
    } finally {
        callId?.let { hangUp(uid, deviceId, line, it) }
    }
}
