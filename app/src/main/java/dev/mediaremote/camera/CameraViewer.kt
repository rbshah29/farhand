package dev.mediaremote.camera

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class CameraViewer(
    private val rtc: Rtc,
    private val cameras: CameraRepository,
    private val relay: RelayRepository,
    private val uid: String,
    private val deviceId: String,
) {
    val picture = SwitchSink()

    private val statusFlow = MutableStateFlow<String?>(CONNECTING)
    val status: StateFlow<String?> = statusFlow

    suspend fun run(): Nothing = keepConnected(statusFlow) {
        val peer = Peer(rtc.factory, picture, relay.servers(uid))
        try {
            cameras.dial(uid, deviceId, Line.LIVE, peer, peer.offer()) {
                statusFlow.value = null
                peer.awaitLost()
            }
        } finally {
            peer.close()
        }
    }
}
