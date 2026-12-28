package dev.mediaremote.executor

const val FADE_MS = 60_000L

fun fadedLevel(start: Int, leftMs: Long): Int =
    ((start * leftMs.coerceIn(0, FADE_MS) + FADE_MS - 1) / FADE_MS).toInt()

class Fader(private val read: () -> Int, private val write: (Int) -> Unit) {
    private var start: Int? = null
    private var last = 0
    private var takenOver = false

    fun step(leftMs: Long) {
        val from = start ?: read().also {
            start = it
            last = it
        }
        if (read() != last) takenOver = true
        val target = fadedLevel(from, leftMs)
        if (takenOver || target == last) return
        write(target)
        last = target
    }

    fun restore() {
        val from = start ?: return
        if (!takenOver && read() == last && last != from) write(from)
        start = null
        takenOver = false
    }
}
