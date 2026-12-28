package dev.mediaremote.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import java.io.IOException
import java.nio.ByteBuffer

class Wire(private val channel: DataChannel) {
    private val inbox = Channel<ByteArray>(Channel.UNLIMITED)
    val incoming: ReceiveChannel<ByteArray> = inbox
    private val drained = Channel<Unit>(Channel.CONFLATED)
    private val opened = CompletableDeferred<Unit>()

    init {
        channel.registerObserver(Events())
        noteState()
    }

    suspend fun awaitOpen(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) { opened.await() } != null

    suspend fun send(message: ByteArray) {
        while (channel.state() == DataChannel.State.OPEN && channel.bufferedAmount() > MOST_BUFFERED) {
            withTimeoutOrNull(DRAIN_CHECK_MS) { drained.receive() }
        }
        if (!channel.send(DataChannel.Buffer(ByteBuffer.wrap(message), true))) throw IOException("Connection closed")
    }

    fun dispose() {
        inbox.close()
        channel.unregisterObserver()
        channel.dispose()
    }

    private fun noteState() {
        when (channel.state()) {
            DataChannel.State.OPEN -> opened.complete(Unit)
            DataChannel.State.CLOSED -> inbox.close()
            else -> Unit
        }
    }

    private inner class Events : DataChannel.Observer {
        override fun onBufferedAmountChange(previous: Long) {
            drained.trySend(Unit)
        }

        override fun onStateChange() = noteState()

        override fun onMessage(buffer: DataChannel.Buffer) {
            inbox.trySend(ByteArray(buffer.data.remaining()).also { buffer.data.get(it) })
        }
    }

    private companion object {
        const val MOST_BUFFERED = 512L * 1024
        const val DRAIN_CHECK_MS = 200L
    }
}
