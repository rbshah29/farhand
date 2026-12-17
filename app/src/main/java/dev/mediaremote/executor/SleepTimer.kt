package dev.mediaremote.executor

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SleepTimer(
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
    private val onFinished: () -> Unit,
) {
    var endsAtMs: Long? = null
        private set

    private var job: Job? = null

    fun start(minutes: Int) {
        job?.cancel()
        val durationMs = minutes * 60_000L
        val deadline = SystemClock.elapsedRealtime() + durationMs
        endsAtMs = System.currentTimeMillis() + durationMs
        job = scope.launch {
            while (true) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) break
                delay(remaining.coerceAtMost(CHECK_MS))
            }
            endsAtMs = null
            onFinished()
            onChanged()
        }
        onChanged()
    }

    fun cancel() {
        job?.cancel()
        job = null
        if (endsAtMs == null) return
        endsAtMs = null
        onChanged()
    }

    private companion object {
        const val CHECK_MS = 15_000L
    }
}
