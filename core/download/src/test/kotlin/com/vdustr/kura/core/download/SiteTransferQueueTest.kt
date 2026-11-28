package com.vdustr.kura.core.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteTransferQueueTest {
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
