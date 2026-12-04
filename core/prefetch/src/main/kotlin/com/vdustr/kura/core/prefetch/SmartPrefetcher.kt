package com.vdustr.kura.core.prefetch

import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.RequestPriority
import com.vdustr.kura.source.api.SiteSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Windowed prefetcher that warms L2 Disk Cache for upcoming Reader media (`current + 1 .. current + N`)
 * and Feed post metadata, cancelling out-of-window jobs immediately on scroll-away and skipping
 * items already archived in L3 Offline Vault.
 */
class SmartPrefetcher(
    private val mediaTarget: MediaPrefetchTarget,
    private val policyChecker: NetworkPolicyChecker,
    private val vaultLocator: VaultMediaLocator = NoOpVaultMediaLocator,
    initialConfig: PrefetchConfig = PrefetchConfig(),
) {
    @Volatile
    var config: PrefetchConfig = initialConfig

    private val semaphore = Semaphore(initialConfig.maxConcurrentJobs.coerceAtLeast(1))
    private val readerJobs = mutableMapOf<String, Job>()
    private val feedJobs = mutableMapOf<String, Job>()
    private val lock = Any()

    fun prefetchReaderWindow(
        scope: CoroutineScope,
        siteId: SiteId,
        postId: String,
        currentIndex: Int,
        items: List<MediaItem>,
        sourceOrigin: String? = null,
    ) {
        val currentConfig = config
        if (!policyChecker.shouldPrefetch(currentConfig.mode) || items.isEmpty()) {
            cancelReaderJobs()
            return
        }

        val start = (currentIndex + 1).coerceAtLeast(0)
        val end = (currentIndex + currentConfig.readerAheadCount).coerceAtMost(items.lastIndex)
        val windowItems = if (start <= end) items.subList(start, end + 1) else emptyList()
        val windowKeys = windowItems.mapTo(HashSet()) { readerKey(postId, it.id) }

        synchronized(lock) {
            val stale = readerJobs.keys.filter { it !in windowKeys }
            for (k in stale) {
                readerJobs.remove(k)?.cancel()
            }
        }

        for (item in windowItems) {
            if (vaultLocator.findLocalMediaFile(siteId, postId, item.id) != null) {
                continue
            }
            val key = readerKey(postId, item.id)
            synchronized(lock) {
                if (readerJobs.containsKey(key)) return@synchronized
                val job = scope.launch(RequestPriority.Background) {
                    try {
                        semaphore.withPermit {
                            if (policyChecker.shouldPrefetch(config.mode)) mediaTarget.prefetch(item, sourceOrigin)
                        }
                    } finally {
                        synchronized(lock) {
                            readerJobs.remove(key, coroutineContext[Job])
                        }
                    }
                }
                readerJobs[key] = job
            }
        }
    }

    fun prefetchFeedNextPosts(
        scope: CoroutineScope,
        visibleLastIndex: Int,
        posts: List<PostSummary>,
        siteSource: SiteSource,
    ) {
        val currentConfig = config
        if (!policyChecker.shouldPrefetch(currentConfig.mode) || posts.isEmpty()) {
            cancelFeedJobs()
            return
        }

        val start = (visibleLastIndex + 1).coerceAtLeast(0)
        val end = (visibleLastIndex + currentConfig.feedAheadCount).coerceAtMost(posts.lastIndex)
        val windowPosts = if (start <= end) posts.subList(start, end + 1) else emptyList()
        val windowIds = windowPosts.mapTo(HashSet()) { it.id }

        synchronized(lock) {
            val stale = feedJobs.keys.filter { it !in windowIds }
            for (k in stale) {
                feedJobs.remove(k)?.cancel()
            }
        }

        for (post in windowPosts) {
            synchronized(lock) {
                if (feedJobs.containsKey(post.id)) return@synchronized
                val job = scope.launch(RequestPriority.Background) {
                    try {
                        semaphore.withPermit {
                            if (policyChecker.shouldPrefetch(config.mode)) siteSource.fetchPostDetail(post)
                        }
                    } finally {
                        synchronized(lock) {
                            feedJobs.remove(post.id, coroutineContext[Job])
                        }
                    }
                }
                feedJobs[post.id] = job
            }
        }
    }

    fun cancelAll() {
        cancelReaderJobs()
        cancelFeedJobs()
    }

    private fun cancelReaderJobs() {
        val jobs = synchronized(lock) {
            readerJobs.values.toList().also { readerJobs.clear() }
        }
        jobs.forEach { it.cancel() }
    }

    private fun cancelFeedJobs() {
        val jobs = synchronized(lock) {
            feedJobs.values.toList().also { feedJobs.clear() }
        }
        jobs.forEach { it.cancel() }
    }

    private fun readerKey(postId: String, mediaId: String): String = "$postId:$mediaId"
}
