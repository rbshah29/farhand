package dev.mediaremote.executor

class Focus {
    private var chosen: String? = null
    private var playing: Set<String> = emptySet()

    fun choose(app: String) {
        chosen = app
    }

    fun update(open: List<String>, nowPlaying: Set<String>) {
        val started = nowPlaying - playing
        playing = nowPlaying
        if (chosen !in open || (chosen !in nowPlaying && started.isNotEmpty())) chosen = null
    }

    fun current(open: List<String>): String? =
        chosen?.takeIf { it in open } ?: open.firstOrNull { it in playing } ?: open.firstOrNull()
}
