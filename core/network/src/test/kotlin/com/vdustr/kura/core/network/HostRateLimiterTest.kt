package com.vdustr.kura.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class HostRateLimiterTest {

    @Test
    fun `enforces minimum interval for same host`() {
        var nowMs = 1000L
        val sleeps = mutableListOf<Long>()
        val limiter = HostRateLimiter(
            minIntervalMs = 200L,
            maxConcurrentPerHost = 2,
            clockMs = { nowMs },
            sleeper = { ms ->
                sleeps.add(ms)
                nowMs += ms
            },
        )

        limiter.withPermit("i.imgur.com") {}
        nowMs += 50L
        limiter.withPermit("i.imgur.com") {}

        assertEquals(listOf(150L), sleeps)
    }

    @Test
    fun `does not delay requests to different hosts`() {
        val nowMs = 1000L
        val sleeps = mutableListOf<Long>()
        val limiter = HostRateLimiter(
            minIntervalMs = 200L,
            maxConcurrentPerHost = 2,
            clockMs = { nowMs },
            sleeper = { ms -> sleeps.add(ms) },
        )

        limiter.withPermit("i.imgur.com") {}
        limiter.withPermit("i.meee.com.tw") {}

        assertEquals(emptyList<Long>(), sleeps)
    }
}
