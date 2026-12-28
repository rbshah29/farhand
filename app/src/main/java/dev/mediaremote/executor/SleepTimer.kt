package dev.mediaremote.executor

import android.os.SystemClock
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class TimeLeft(val ms: Long, val moving: Boolean = true)

class SleepTimer(
    private val scope: CoroutineScope,
    private val fader: Fader,
    private val onChanged: () -> Unit,
    private val onFinished: () -> Unit,
) {
    var endsAtMs: Long? = null
        private set
    var untilTrackEnds = false
        private set

    private var job: Job? = null

    fun start(minutes: Int, fade: Boolean) {
        val deadline = SystemClock.elapsedRealtime() + minutes * 60_000L
        run(fade, trackEnd = false) { TimeLeft(deadline - SystemClock.elapsedRealtime()) }
    }

    fun startUntilTrackEnds(fade: Boolean, left: () -> TimeLeft?) = run(fade, trackEnd = true, left)

    fun cancel() {
        job?.cancel()
        job = null
        fader.restore()
        if (endsAtMs == null) return
        clear()
        onChanged()
    }

    private fun run(fade: Boolean, trackEnd: Boolean, left: () -> TimeLeft?) {
        job?.cancel()
        fader.restore()
        untilTrackEnds = trackEnd
        endsAtMs = System.currentTimeMillis() + (left()?.ms ?: 0)
        job = scope.launch {
            while (true) {
                val now = left() ?: break
                if (now.ms <= if (trackEnd) TRACK_END_MARGIN_MS else 0) break
                if (now.moving) updateEnd(now.ms)
                if (fade && now.moving && now.ms <= FADE_MS) fader.step(now.ms)
                delay(if (trackEnd || now.ms <= FADE_MS + CHECK_MS) TICK_MS.coerceAtMost(now.ms) else CHECK_MS)
            }
            clear()
            onFinished()
            onChanged()
            delay(PAUSE_SETTLE_MS)
            fader.restore()
        }
        onChanged()
    }

    private fun updateEnd(leftMs: Long) {
        val end = System.currentTimeMillis() + leftMs
        if (abs(end - (endsAtMs ?: 0)) <= DRIFT_MS) return
        endsAtMs = end
        onChanged()
    }

    private fun clear() {
        endsAtMs = null
        untilTrackEnds = false
    }

    private companion object {
        const val CHECK_MS = 15_000L
        const val TICK_MS = 1_000L
        const val TRACK_END_MARGIN_MS = 1_500L
        const val PAUSE_SETTLE_MS = 1_000L
        const val DRIFT_MS = 3_000L
    }
}
