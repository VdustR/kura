package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface PostDetailDiskStore {
    suspend fun read(key: String): PostDetail?

    suspend fun write(key: String, detail: PostDetail)
}

/**
 * Thread-safe in-memory LRU cache + optional persistent disk metadata store and in-flight
 * deduplicator for [SiteSource.fetchPostDetail]. Allows Feed, Reader, and restarts to reuse
 * already-extracted image URLs and metadata without repeating WebView/network extraction.
 */
class CachingSiteSource(
    private val delegate: SiteSource,
    private val maxDetailEntries: Int = 120,
    private val diskStore: PostDetailDiskStore? = null,
) : SiteSource {

    override val siteId: SiteId get() = delegate.siteId
    override val defaultBoards: List<Board> get() = delegate.defaultBoards

    private val mutex = Mutex()
    private val detailCache = object : LinkedHashMap<String, PostDetail>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PostDetail>?): Boolean =
            size > maxDetailEntries
    }
    private val inFlight = mutableMapOf<String, CompletableDeferred<SourceResult<PostDetail>>>()

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        delegate.fetchBoardPosts(boardKey, cursor)

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        val parserVersion = if (summary.siteId == SiteId.PTT_BEAUTY) "body-v2:" else ""
        val key = "$parserVersion${summary.siteId.name}:${summary.boardKey}:${summary.id}"
        var owner = false
        val deferred: CompletableDeferred<SourceResult<PostDetail>> = mutex.withLock {
            detailCache[key]?.takeIf { delegate.canReuseDetail(summary, it) }?.let { cached ->
                return SourceResult.Success(cached)
            }
            inFlight[key] ?: CompletableDeferred<SourceResult<PostDetail>>().also {
                inFlight[key] = it
                owner = true
            }
        }

        if (!owner) {
            return try {
                deferred.await()
            } catch (e: CancellationException) {
                // A visible request can outlive the prefetch that first owned this key.
                currentCoroutineContext().ensureActive()
                fetchPostDetail(summary)
            }
        }

        return try {
            val diskCached = runCatching { diskStore?.read(key) }.getOrNull()
            if (diskCached != null && delegate.canReuseDetail(summary, diskCached)) {
                mutex.withLock {
                    detailCache[key] = diskCached
                    inFlight.remove(key)
                }
                val hit = SourceResult.Success(diskCached)
                deferred.complete(hit)
                return hit
            }

            val result = delegate.fetchPostDetail(summary)
            val reusable = (result as? SourceResult.Success)?.data?.takeIf { delegate.canReuseDetail(summary, it) }
            if (reusable != null) {
                runCatching { diskStore?.write(key, reusable) }
            }
            mutex.withLock {
                if (reusable != null) {
                    detailCache[key] = reusable
                }
                inFlight.remove(key)
            }
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                mutex.withLock { inFlight.remove(key) }
                deferred.completeExceptionally(t)
            }
            throw t
        }
    }
}
