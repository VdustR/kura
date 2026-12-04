package com.vdustr.kura.source.api

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class BrowseFirstQueue(private val permits: Int = 1) {
    init {
        require(permits > 0)
    }

    private class Turn(val priority: RequestPriority) {
        val ready = CompletableDeferred<Unit>()
    }

    private val waiting = linkedSetOf<Turn>()
    private var running = 0

    suspend fun <T> withPermit(block: suspend () -> T): T {
        val turn = Turn(RequestPriority.current())
        val queued = synchronized(waiting) {
            if (running < permits) {
                running++
                false
            } else {
                waiting.add(turn)
            }
        }
        try {
            if (queued) turn.ready.await()
            currentCoroutineContext().ensureActive()
            return block()
        } finally {
            val next = synchronized(waiting) {
                // A cancelled waiter releases a permit only after ownership has passed to it.
                if (waiting.remove(turn)) return@synchronized null
                val selected = waiting.firstOrNull { it.priority.isBrowsing } ?: waiting.firstOrNull()
                if (selected == null) running-- else waiting.remove(selected)
                selected
            }
            next?.ready?.complete(Unit)
        }
    }
}
