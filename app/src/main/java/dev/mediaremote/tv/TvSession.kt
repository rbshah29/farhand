package dev.mediaremote.tv

import java.io.IOException
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val SILENCE_LIMIT_MS = 16_000
private const val RETRY_MS = 3_000L
private const val SEARCH_MS = 4_000L

class TvSession(private val repository: TvRepository, private val tv: PairedTv, private val port: Int = TV_REMOTE_PORT) {
    private val mutableState = MutableStateFlow(TvState())
    val state: StateFlow<TvState> = mutableState.asStateFlow()

    private var outgoing: Channel<ByteArray>? = null
    private var host = tv.host
    private var features = 0
    private var counters = TextCounters()

    suspend fun run() {
        while (true) {
            mutableState.update { it.copy(status = TvLinkStatus.CONNECTING) }
            val problem = connect()
            mutableState.value = TvState(TvLinkStatus.FAILED, repository.network.explain(problem, host))
            if (!problem.retry) return
            if (problem == TvProblem.UNREACHABLE || problem == TvProblem.NOT_ANDROID_TV) {
                findNewHost()?.let { host = it }
            }
            delay(RETRY_MS)
        }
    }

    fun press(key: TvKey): Boolean = send(TvMessages.key(key))

    fun type(text: String): Boolean = text.isNotEmpty() && send(TvMessages.text(text, counters))

    fun open(app: TvApp): Boolean = send(TvMessages.openLink(app.link))

    private fun send(message: ByteArray): Boolean =
        state.value.status == TvLinkStatus.CONNECTED && outgoing?.trySend(message)?.isSuccess == true

    private suspend fun connect(): TvProblem = withContext(Dispatchers.IO) {
        val socket = TvSocket(repository.identity, host, port)
        var started = false
        try {
            coroutineScope {
                launch {
                    try {
                        awaitCancellation()
                    } finally {
                        socket.close()
                    }
                }
                socket.connect(expectedId = tv.id, readTimeoutMs = SILENCE_LIMIT_MS)
                val queue = Channel<ByteArray>(Channel.BUFFERED)
                outgoing = queue
                launch { for (message in queue) socket.send(message) }
                receiveAll(socket) { message ->
                    if (message is TvMessage.Started) started = true
                    handle(message)?.let { queue.send(it) }
                }
            }
        } catch (e: TvException) {
            currentCoroutineContext().ensureActive()
            e.problem
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (!started && e is SSLException) TvProblem.NOT_PAIRED else TvProblem.LOST
        } finally {
            outgoing = null
            socket.close()
        }
    }

    private suspend fun receiveAll(socket: TvSocket, onMessage: suspend (TvMessage) -> Unit): Nothing {
        while (true) onMessage(TvMessages.decode(socket.receive()))
    }

    private fun handle(message: TvMessage): ByteArray? {
        when (message) {
            is TvMessage.Configure -> {
                features = message.features and TvFeature.WANTED
                return TvMessages.configure(features)
            }
            TvMessage.SetActive -> return TvMessages.setActive(features)
            is TvMessage.Ping -> return TvMessages.pong(message.id)
            is TvMessage.Started -> mutableState.update {
                it.copy(
                    status = TvLinkStatus.CONNECTED,
                    problem = null,
                    on = message.on,
                    canType = features and TvFeature.TEXT != 0,
                    canOpenApps = features and TvFeature.APP_LINKS != 0,
                )
            }
            is TvMessage.VolumeChanged -> mutableState.update { it.copy(volume = message.volume) }
            is TvMessage.AppFocused -> counters = message.counters
            is TvMessage.FieldFocused -> counters = counters.copy(field = message.field)
            is TvMessage.TextEdited -> counters = TextCounters(
                ime = counters.ime.takeIf { it != 0 } ?: message.counters.ime,
                field = counters.field.takeIf { it != 0 } ?: message.counters.field,
            )
            TvMessage.Other -> Unit
        }
        return null
    }

    private suspend fun findNewHost(): String? {
        var found = emptyList<FoundTv>()
        withTimeoutOrNull(SEARCH_MS) { repository.network.discover().collect { found = it } }
        return found.map { it.host }.filter { it != host }.firstOrNull { isPairedTv(it) }
            ?.also { repository.move(tv.id, it) }
    }

    private suspend fun isPairedTv(host: String): Boolean = withContext(Dispatchers.IO) {
        TvSocket(repository.identity, host, port).use {
            try {
                it.connect(expectedId = tv.id, readTimeoutMs = SILENCE_LIMIT_MS)
                true
            } catch (_: TvException) {
                false
            }
        }
    }
}
