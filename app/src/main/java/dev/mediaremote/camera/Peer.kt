package dev.mediaremote.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class Peer(
    factory: PeerConnectionFactory,
    private val video: VideoSink? = null,
    private val relay: List<PeerConnection.IceServer> = emptyList(),
) {
    private val gathering = MutableStateFlow(IceGatheringState.NEW)
    private val addresses = MutableStateFlow<List<String>>(emptyList())
    private val connectionState = MutableStateFlow(PeerConnectionState.NEW)
    val state: StateFlow<PeerConnectionState> = connectionState
    private val wires = CopyOnWriteArrayList<Wire>()
    val offeredWire = CompletableDeferred<Wire>()

    private val connection = factory.createPeerConnection(
        PeerConnection.RTCConfiguration(
            relay + PeerConnection.IceServer.builder(STUN_SERVER).createIceServer(),
        ).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN },
        Events(),
    ) ?: throw IOException("Could not create a connection")

    val hasRelay: Boolean get() = relay.isNotEmpty()

    fun openWire(): Wire = Wire(connection.createDataChannel("recordings", DataChannel.Init())).also { wires += it }

    suspend fun offer(media: Boolean = true): String {
        if (media) receiveMedia()
        return describe { connection.createOffer(it, MediaConstraints()) }
    }

    private fun receiveMedia() {
        val receive = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, receive)
        connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, receive)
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

    fun close() {
        wires.forEach { it.dispose() }
        connection.dispose()
    }

    private suspend fun describe(create: (SdpObserver) -> Unit): String {
        val description = await(create) ?: throw IOException("No description")
        await { connection.setLocalDescription(it, description) }
        withTimeoutOrNull(if (hasRelay) RELAY_GATHER_MS else GATHER_MS) { awaitAddresses() }
        return connection.localDescription.description
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun awaitAddresses() {
        combine(gathering, addresses) { state, found ->
            if (hasRelay) {
                found.any { RELAY_ADDRESS in it }
            } else {
                state == IceGatheringState.COMPLETE && found.any { PUBLIC_ADDRESS in it }
            }
        }.mapLatest { ready ->
            delay(SETTLE_MS)
            ready
        }.first { it }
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

        override fun onIceCandidate(candidate: IceCandidate) = addresses.update { it + candidate.sdp }

        override fun onConnectionChange(state: PeerConnectionState) {
            connectionState.value = state
        }

        override fun onTrack(transceiver: RtpTransceiver) {
            val track = transceiver.receiver.track()
            if (track is VideoTrack && video != null) track.addSink(video)
        }

        override fun onDataChannel(channel: DataChannel) {
            val wire = Wire(channel)
            wires += wire
            offeredWire.complete(wire)
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private companion object {
        const val STUN_SERVER = "stun:stun.l.google.com:19302"
        const val PUBLIC_ADDRESS = " typ srflx "
        const val RELAY_ADDRESS = " typ relay "
        const val GATHER_MS = 3_000L
        const val RELAY_GATHER_MS = 6_000L
        const val SETTLE_MS = 250L
        const val RECOVERY_MS = 10_000L
        val LOST = setOf(PeerConnectionState.FAILED, PeerConnectionState.CLOSED)
    }
}
