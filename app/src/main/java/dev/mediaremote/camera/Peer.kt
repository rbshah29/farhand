package dev.mediaremote.camera

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnection.IceGatheringState
import org.webrtc.PeerConnection.PeerConnectionState
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class Peer(factory: PeerConnectionFactory, private val video: VideoSink? = null) {
    private val gathering = MutableStateFlow(IceGatheringState.NEW)
    private val connectionState = MutableStateFlow(PeerConnectionState.NEW)
    val state: StateFlow<PeerConnectionState> = connectionState

    private val connection = factory.createPeerConnection(
        PeerConnection.RTCConfiguration(
            listOf(PeerConnection.IceServer.builder(STUN_SERVER).createIceServer()),
        ).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN },
        Events(),
    ) ?: throw IOException("Could not create a connection")

    suspend fun offer(): String {
        val receive = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, receive)
        connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, receive)
        return describe { connection.createOffer(it, MediaConstraints()) }
    }

    suspend fun answer(offer: String, tracks: List<MediaStreamTrack>): String {
        await { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        tracks.forEach { connection.addTrack(it) }
        return describe { connection.createAnswer(it, MediaConstraints()) }
    }

    suspend fun accept(answer: String) {
        await { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }
    }

    suspend fun awaitLost() {
        while (true) {
            state.first { it in LOST || it == PeerConnectionState.DISCONNECTED }
            val recovered = withTimeoutOrNull(RECOVERY_MS) {
                state.first { it in LOST || it == PeerConnectionState.CONNECTED } == PeerConnectionState.CONNECTED
            }
            if (recovered != true) return
        }
    }

    fun close() = connection.dispose()

    private suspend fun describe(create: (SdpObserver) -> Unit): String {
        val description = await(create) ?: throw IOException("No description")
        await { connection.setLocalDescription(it, description) }
        withTimeoutOrNull(GATHER_MS) { gathering.first { it == IceGatheringState.COMPLETE } }
        return connection.localDescription.description
    }

    private suspend fun await(start: (SdpObserver) -> Unit): SessionDescription? =
        suspendCancellableCoroutine { waiting ->
            start(
                object : SdpObserver {
                    override fun onCreateSuccess(description: SessionDescription) = waiting.resume(description)
                    override fun onSetSuccess() = waiting.resume(null)
                    override fun onCreateFailure(error: String?) = waiting.resumeWithException(IOException(error))
                    override fun onSetFailure(error: String?) = waiting.resumeWithException(IOException(error))
                },
            )
        }

    private inner class Events : PeerConnection.Observer {
        override fun onIceGatheringChange(state: IceGatheringState) {
            gathering.value = state
        }

        override fun onConnectionChange(state: PeerConnectionState) {
            connectionState.value = state
        }

        override fun onTrack(transceiver: RtpTransceiver) {
            val track = transceiver.receiver.track()
            if (track is VideoTrack && video != null) track.addSink(video)
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidate(candidate: IceCandidate?) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onDataChannel(channel: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private companion object {
        const val STUN_SERVER = "stun:stun.l.google.com:19302"
        const val GATHER_MS = 3_000L
        const val RECOVERY_MS = 10_000L
        val LOST = setOf(PeerConnectionState.FAILED, PeerConnectionState.CLOSED)
    }
}
