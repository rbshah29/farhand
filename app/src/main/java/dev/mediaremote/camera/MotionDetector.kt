package dev.mediaremote.camera

import kotlin.math.abs

class MotionDetector {
    private var background: FloatArray? = null
    private var startedAtMs = 0L
    private var hits = 0
    private var lastAlertMs: Long? = null

    fun reset() {
        background = null
        hits = 0
    }

    fun onFrame(cells: IntArray, nowMs: Long): Boolean {
        val known = background
        if (known == null || known.size != cells.size) {
            background = FloatArray(cells.size) { cells[it].toFloat() }
            startedAtMs = nowMs
            hits = 0
            return false
        }
        val differences = FloatArray(cells.size) { cells[it] - known[it] }
        val lighting = differences.sorted()[cells.size / 2]
        val changed = differences.count { abs(it - lighting) > CELL_THRESHOLD }
        for (i in cells.indices) known[i] += differences[i] * ADAPT_RATE
        hits = if (changed >= MIN_CELLS) hits + 1 else 0
        if (hits < MIN_HITS || nowMs - startedAtMs < WARM_UP_MS) return false
        if (lastAlertMs?.let { nowMs - it < QUIET_MS } == true) return false
        lastAlertMs = nowMs
        return true
    }

    companion object {
        const val WARM_UP_MS = 5_000L
        const val QUIET_MS = 60_000L
        private const val CELL_THRESHOLD = 18f
        private const val MIN_CELLS = 2
        private const val MIN_HITS = 2
        private const val ADAPT_RATE = 0.1f
    }
}
