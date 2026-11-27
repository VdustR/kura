package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe in-memory LRU cache and in-flight request deduplicator for [SiteSource.fetchPostDetail].
 * Allows Feed cover/[nP] enrichment and Reader opening to share the same fetched [PostDetail]
 * without issuing duplicate network requests.
 */
class CachingSiteSource(
    private val delegate: SiteSource,
    private val maxDetailEntries: Int = 120,
) : SiteSource {

    override val siteId: SiteId get() = delegate.siteId
    override val defaultBoards: List<Board> get() = delegate.defaultBoards

    private val mutex = Mutex()
    private val detailCache = object : LinkedHashMap<String, PostDetail>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PostDetail>?): Boolean {
            return size > maxDetailEntries
        }
    }
    private val inFlight = mutableMapOf<String, CompletableDeferred<SourceResult<PostDetail>>>()

    override suspend fun fetchBoardPosts(
        boardKey: String,
        cursor: String?,
    ): SourceResult<PostPage> = delegate.fetchBoardPosts(boardKey, cursor)

    override suspend fun fetchPostDetail(
        summary: PostSummary,
    ): SourceResult<PostDetail> {
        val key = "${summary.siteId.name}:${summary.boardKey}:${summary.id}"
        var owner = false
        val deferred: CompletableDeferred<SourceResult<PostDetail>> = mutex.withLock {
            detailCache[key]?.let { cached ->
                return SourceResult.Success(cached)
            }
            inFlight[key] ?: CompletableDeferred<SourceResult<PostDetail>>().also {
                inFlight[key] = it
                owner = true
            }
        }

        if (!owner) {
            return deferred.await()
        }

        return try {
            val result = delegate.fetchPostDetail(summary)
            mutex.withLock {
                if (result is SourceResult.Success) {
                    detailCache[key] = result.data
                }
                inFlight.remove(key)
            }
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            mutex.withLock {
                inFlight.remove(key)
            }
            deferred.completeExceptionally(t)
            throw t
        }
    }
}
