package com.vdustr.kura.core.network

import com.vdustr.kura.source.api.RequestPriority
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive

/** Identical callers share a result. An already dispatched request finishes to observe any 429. */
class DcardRequestQueue<K, V>(
    private val cooldown: DcardCooldown,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private class Request<V> {
        val priority = RequestPriority.Shared()
        lateinit var result: Deferred<V>
        var callers = 0
        var dispatched = false
    }

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val pending = mutableMapOf<K, Request<V>>()

    suspend fun run(key: K, load: suspend () -> V): V {
        val request = synchronized(pending) {
            pending.getOrPut(key) {
                Request<V>().also { entry ->
                    entry.result = scope.async(entry.priority, start = CoroutineStart.LAZY) {
                        cooldown.requests.withPermit {
                            cooldown.paceRequest()
                            synchronized(pending) {
                                ensureActive()
                                entry.dispatched = true
                            }
                            load()
                        }
                    }
                    entry.result.invokeOnCompletion {
                        synchronized(pending) { pending.remove(key, entry) }
                    }
                }
            }.also { it.callers++ }
        }
        try {
            return request.priority.withCaller { request.result.await() }
        } finally {
            synchronized(pending) {
                request.callers--
                if (request.callers == 0 && !request.dispatched) {
                    pending.remove(key, request)
                    request.result.cancel()
                }
            }
        }
    }
}
