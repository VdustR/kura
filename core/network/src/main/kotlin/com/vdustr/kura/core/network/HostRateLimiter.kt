package com.vdustr.kura.core.network

import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

/**
 * Per-host rate limiter that enforces both a minimum interval between request starts
 * and a maximum number of concurrent requests per host, without blocking unrelated hosts.
 */
class HostRateLimiter(
    private val minIntervalMs: Long = 150L,
    private val maxConcurrentPerHost: Int = 4,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = Thread::sleep,
) {
    private class HostState(maxConcurrent: Int) {
        val semaphore = Semaphore(maxConcurrent)
        val timeLock = Any()
        var lastRequestAtMs: Long = Long.MIN_VALUE
    }

    private val states = ConcurrentHashMap<String, HostState>()

    fun <T> withPermit(host: String, block: () -> T): T {
        val normalizedHost = host.lowercase()
        val state = states.computeIfAbsent(normalizedHost) { HostState(maxConcurrentPerHost) }
        state.semaphore.acquire()
        try {
            if (minIntervalMs > 0L) {
                var sleepMs = 0L
                synchronized(state.timeLock) {
                    val now = clockMs()
                    if (state.lastRequestAtMs != Long.MIN_VALUE) {
                        val elapsed = now - state.lastRequestAtMs
                        if (elapsed < minIntervalMs) {
                            sleepMs = minIntervalMs - elapsed
                        }
                    }
                    state.lastRequestAtMs = now + sleepMs
                }
                if (sleepMs > 0L) {
                    sleeper(sleepMs)
                }
            }
            return block()
        } finally {
            state.semaphore.release()
        }
    }
}

class RateLimitInterceptor(
    private val rateLimiter: HostRateLimiter,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return rateLimiter.withPermit(request.url.host) {
            chain.proceed(request)
        }
    }
}
