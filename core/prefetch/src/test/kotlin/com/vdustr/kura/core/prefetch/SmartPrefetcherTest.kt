package com.vdustr.kura.core.prefetch

import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartPrefetcherTest {

    @Test
    fun `prefetches only readerAheadCount items and skips L3 vault files`() = runTest {
        val prefetched = mutableListOf<String>()
        val target = object : MediaPrefetchTarget {
            override suspend fun prefetch(item: MediaItem, sourceOrigin: String?) {
                prefetched.add(item.id)
            }
        }
        val vaultLocator = object : VaultMediaLocator {
            override fun findLocalMediaFile(siteId: SiteId, postId: String, mediaId: String): File? {
                return if (mediaId == "m2") File("/tmp/fake-m2.jpg") else null
            }
        }
        val prefetcher = SmartPrefetcher(
            mediaTarget = target,
            policyChecker = object : NetworkPolicyChecker {
                override fun shouldPrefetch(mode: NetworkPrefetchMode): Boolean = true
            },
            vaultLocator = vaultLocator,
            initialConfig = PrefetchConfig(readerAheadCount = 3),
        )

        val items = (0..5).map { MediaItem("m$it", "https://i.imgur.com/$it.jpg") }
        prefetcher.prefetchReaderWindow(this, SiteId.PTT_BEAUTY, "post1", currentIndex = 0, items = items)
        advanceUntilIdle()

        // m1, m2 (skipped because in L3 vault), m3
        assertEquals(listOf("m1", "m3"), prefetched)
    }

    @Test
    fun `cancels out-of-window jobs when user scrolls past`() = runTest {
        val started = mutableListOf<String>()
        val completed = mutableListOf<String>()
        val target = object : MediaPrefetchTarget {
            override suspend fun prefetch(item: MediaItem, sourceOrigin: String?) {
                started.add(item.id)
                delay(500)
                completed.add(item.id)
            }
        }
        val prefetcher = SmartPrefetcher(
            mediaTarget = target,
            policyChecker = object : NetworkPolicyChecker {
                override fun shouldPrefetch(mode: NetworkPrefetchMode): Boolean = true
            },
            initialConfig = PrefetchConfig(readerAheadCount = 2, maxConcurrentJobs = 4),
        )

        val items = (0..6).map { MediaItem("m$it", "https://i.imgur.com/$it.jpg") }
        prefetcher.prefetchReaderWindow(this, SiteId.PTT_BEAUTY, "post1", currentIndex = 0, items = items)
        advanceTimeBy(100)
        assertEquals(listOf("m1", "m2"), started)

        // Jump ahead to index 4 -> m1 and m2 are out of window (5..6) and must be cancelled
        prefetcher.prefetchReaderWindow(this, SiteId.PTT_BEAUTY, "post1", currentIndex = 4, items = items)
        advanceUntilIdle()

        assertTrue("m1" !in completed)
        assertTrue("m2" !in completed)
        assertEquals(listOf("m5", "m6"), completed)
    }

    @Test
    fun `respects disabled or wifi-only policy`() = runTest {
        val prefetched = mutableListOf<String>()
        val target = object : MediaPrefetchTarget {
            override suspend fun prefetch(item: MediaItem, sourceOrigin: String?) {
                prefetched.add(item.id)
            }
        }
        val prefetcher = SmartPrefetcher(
            mediaTarget = target,
            policyChecker = object : NetworkPolicyChecker {
                override fun shouldPrefetch(mode: NetworkPrefetchMode): Boolean = false
            },
        )
        val items = (0..2).map { MediaItem("m$it", "https://i.imgur.com/$it.jpg") }
        prefetcher.prefetchReaderWindow(this, SiteId.PTT_BEAUTY, "post1", currentIndex = 0, items = items)
        advanceUntilIdle()

        assertTrue(prefetched.isEmpty())
    }
}
