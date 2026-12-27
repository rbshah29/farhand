package dev.mediaremote.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class VolumeSteps(private val scope: CoroutineScope, private val send: (Int) -> Unit) {
    private var waiting = 0
    private var job: Job? = null

    fun add(steps: Int) {
        waiting += steps
        if (job?.isActive == true) return
        job = scope.launch {
            delay(WINDOW_MS)
            val total = waiting
            waiting = 0
            if (total != 0) send(total)
        }
    }

    private companion object {
        const val WINDOW_MS = 150L
    }
}
