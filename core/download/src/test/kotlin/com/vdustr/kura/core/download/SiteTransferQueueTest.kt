package com.vdustr.kura.core.download

import com.vdustr.kura.source.api.RequestPriority
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteTransferQueueTest {
    @Test
    fun browsingGetsTheNextTurnAheadOfWaitingDownloads() = runTest {
        val queue = SiteTransferQueue()
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val site = "https://a.example"
        launch(RequestPriority.Background) {
            queue.run(site) {
                events += "in flight"
                release.await()
            }
        }
        for ((name, priority) in listOf(
            "download 1" to RequestPriority.Background,
            "visible 1" to RequestPriority.Browsing,
            "download 2" to RequestPriority.Background,
            "visible 2" to RequestPriority.Browsing,
        )) {
            launch(priority) { queue.run(site) { events += name } }
        }
        runCurrent()
        assertEquals(listOf("in flight"), events)
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("in flight", "visible 1", "visible 2", "download 1", "download 2"), events)
    }

    @Test
    fun cancellationDuringHandoffAndFailedTransferBothReleaseTheirTurn() = runTest {
        val queue = SiteTransferQueue()
        val site = "https://example.org"
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        launch { queue.run(site) { release.await() } }
        val cancelled = launch { queue.run(site) { events += "cancelled" } }
        val removed = launch { queue.run(site) { events += "removed" } }
        launch(RequestPriority.Background) { queue.run(site) { events += "download" } }
        launch {
            val result = runCatching {
                queue.run(site) {
                    events += "failed"
                    error("disconnect")
                }
            }
            assertEquals("disconnect", result.exceptionOrNull()?.message)
        }
        runCurrent()
        removed.cancel()
        release.complete(Unit)
        launch { cancelled.cancel() }
        runCurrent()
        assertEquals(listOf("failed", "download"), events)
    }

    @Test
    fun anotherSiteCanFinishWhileTheSameSiteWaits() = runTest {
        val queue = SiteTransferQueue()
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        launch {
            queue.run("https://www.example.org/album") {
                events += "archive"
                release.await()
            }
        }
        launch { queue.run("https://example.org/reader") { events += "reader" } }
        launch { queue.run("https://example.net/") { events += "other" } }
        runCurrent()
        assertEquals(listOf("archive", "other"), events)
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("archive", "other", "reader"), events)
    }
}
