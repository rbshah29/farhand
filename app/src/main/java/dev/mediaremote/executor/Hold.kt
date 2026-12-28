package dev.mediaremote.executor

class Hold {
    private val waiting = mutableSetOf<String>()
    private val paused = mutableSetOf<String>()

    fun start(playing: Set<String>) {
        waiting.clear()
        paused.clear()
        waiting += playing
    }

    fun update(playing: Set<String>) {
        paused.removeAll(playing)
        val stopped = waiting - playing
        waiting -= stopped
        paused += stopped
    }

    fun release(playing: Set<String>): Set<String> {
        update(playing)
        val resume = if ((playing - waiting).isEmpty()) paused + waiting else emptySet()
        waiting.clear()
        paused.clear()
        return resume
    }
}
