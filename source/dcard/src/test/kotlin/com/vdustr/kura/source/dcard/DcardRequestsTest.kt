package com.vdustr.kura.source.dcard

import com.vdustr.kura.core.network.DcardCooldown
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DcardRequestsTest {
    @Test
    fun `new requests share minimum start spacing while duplicate callers reuse the response`() = runTest {
        val starts = mutableListOf<Long>()
        val gate = DcardRequests({ _, _ ->
            starts += testScheduler.currentTime
            WebViewFetchResult.Success("{}")
        }, DcardCooldown(elapsedMs = { testScheduler.currentTime }), StandardTestDispatcher(testScheduler))
        val first = async { gate.fetchJson("board", "list") }
        val duplicate = async { gate.fetchJson("board", "list") }
        val second = async { gate.fetchJson("board", "detail") }
        listOf(first, duplicate, second).forEach { it.await() }
        assertEquals(listOf(0L, 1_000L), starts)
    }

    @Test
    fun `cancelled prefetch leaves no queued work and an active 429 blocks the waiting reader`() = runTest {
        val reply = CompletableDeferred<WebViewFetchResult>()
        val calls = mutableListOf<String>()
        var time = 1_000L
        val gate = DcardRequests({ _, api ->
            calls.add(api)
            if (api == "list") reply.await() else WebViewFetchResult.Success("{}")
        }, DcardCooldown(now = { time }), StandardTestDispatcher(testScheduler))

        val list = async { gate.fetchJson("board", "list") }
        runCurrent()
        val prefetch = async { gate.fetchJson("post1", "1") }
        val reader = async { gate.fetchJson("post2", "2") }
        runCurrent()
        list.cancelAndJoin()
        prefetch.cancelAndJoin()
        reply.complete(WebViewFetchResult.HttpError(429, "busy", "10"))
        assertEquals(429, (reader.await() as WebViewFetchResult.HttpError).statusCode)
        assertEquals(listOf("list"), calls)
        time += 10_000
        assertEquals(WebViewFetchResult.Success("{}"), gate.fetchJson("post2", "2"))
        assertEquals(listOf("list", "2"), calls)
    }
}
