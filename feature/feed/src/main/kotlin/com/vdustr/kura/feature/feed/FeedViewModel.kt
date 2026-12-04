package com.vdustr.kura.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowseFirstQueue
import com.vdustr.kura.source.api.RequestPriority
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.api.loadWithin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class FeedViewModel(
    private val sources: Map<SiteId, SiteSource>,
    initialSite: SiteId = sources.keys.firstOrNull() ?: SiteId.PTT_BEAUTY,
) : ViewModel() {

    constructor(
        siteSource: SiteSource,
        boardKey: String = siteSource.defaultBoards.firstOrNull()?.boardKey ?: "Beauty",
    ) : this(
        sources = mapOf(siteSource.siteId to siteSource),
        initialSite = siteSource.siteId,
    )

    private val _uiState = MutableStateFlow(
        FeedUiState(
            selectedSite = initialSite,
            supportedSites = sources.keys,
        ),
    )
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    @Volatile private var visiblePostIds = emptySet<String>()
    private val enrichmentSlots = BrowseFirstQueue(3)
    private val enrichmentJobs = mutableMapOf<String, Job>()
    private val savedFeeds = mutableMapOf<SiteId, FeedUiState>()
    private val cursorsBySite = mutableMapOf<SiteId, MutableSet<String>>()
    private val consumedCursors: MutableSet<String>
        get() = cursorsBySite.getOrPut(_uiState.value.selectedSite) { mutableSetOf() }
    private var boardJob: Job? = null
    private var pendingEnrichJob: Job? = null

    private fun activeSource(): SiteSource? = sources[_uiState.value.selectedSite]
    val boards get() = activeSource()?.defaultBoards.orEmpty()

    val selectedBoard get() = boards.firstOrNull { it.boardKey == _uiState.value.selectedBoardKey }
        ?: boards.firstOrNull()

    private fun activeBoardKey(): String = selectedBoard?.boardKey ?: "Beauty"

    init {
        loadInitial()
    }

    fun loadInitial() = loadFirstPage(refreshing = false)

    fun refresh() = loadFirstPage(refreshing = true)

    private fun loadFirstPage(refreshing: Boolean) {
        val state = _uiState.value
        if (state.isLoadingInitial || state.isRefreshing) return
        val source = activeSource() ?: return
        val boardKey = activeBoardKey()
        boardJob?.cancel()
        cancelAllEnrichments()
        _uiState.update {
            it.copy(
                isLoadingInitial = !refreshing,
                isRefreshing = refreshing,
                isLoadingMore = false,
                appendFailed = false,
                enrichingIds = emptySet(),
                enrichedIds = emptySet(),
                failure = null,
            )
        }
        boardJob = viewModelScope.launch {
            val result = loadWithin(35_000L) { source.fetchBoardPosts(boardKey, null) }
            ensureActive()
            _uiState.update { current ->
                val loaded = current.copy(isLoadingInitial = false, isRefreshing = false)
                if (result is SourceResult.Success) consumedCursors.clear()
                when (result) {
                    is SourceResult.Success -> loaded.copy(
                        posts = result.data.items.distinctBy { it.id },
                        nextCursor = result.data.nextCursor,
                    )
                    is SourceResult.Failure -> loaded.copy(failure = result.error)
                }
            }
        }
    }

    fun loadMore() {
        val source = activeSource() ?: return
        val boardKey = activeBoardKey()
        val state = _uiState.value
        val cursor = state.nextCursor ?: return
        if (state.isLoadingMore || state.isLoadingInitial || state.isRefreshing) return

        _uiState.update { it.copy(isLoadingMore = true, failure = null, appendFailed = false) }
        boardJob = viewModelScope.launch {
            val result = loadWithin(35_000L) { source.fetchBoardPosts(boardKey, cursor) }
            ensureActive()
            _uiState.update { current ->
                when (result) {
                    is SourceResult.Success -> {
                        consumedCursors.add(cursor)
                        val existingIds = current.posts.mapTo(HashSet()) { it.id }
                        current.copy(
                            posts = current.posts + result.data.items.filter { existingIds.add(it.id) },
                            nextCursor = result.data.nextCursor?.takeUnless(consumedCursors::contains),
                            isLoadingMore = false,
                            failure = null,
                        )
                    }
                    is SourceResult.Failure -> current.copy(
                        isLoadingMore = false,
                        failure = result.error,
                        appendFailed = true,
                    )
                }
            }
        }
    }

    /**
     * Lazily enriches visible posts within a bidirectional buffer (`visible - 2 .. visible + 4`)
     * with their first-image cover and image count (`[nP]`). Out-of-window enrichment jobs are
     * cancelled immediately on scroll, while new enrichment starts are debounced by 150ms so
     * fast flings do not spin up wasted WebView/network work.
     */
    fun onVisiblePostsChanged(visibleIds: List<String>, prefetchAllowed: Boolean = true) {
        visiblePostIds = visibleIds.toSet()
        if (visibleIds.isEmpty()) {
            cancelAllEnrichments()
            _uiState.update { it.copy(enrichingIds = emptySet()) }
            return
        }
        val state = _uiState.value
        val posts = state.posts
        if (posts.isEmpty()) return

        val visibleSet = visiblePostIds
        val visibleIndices = posts.indices.filter { posts[it].id in visibleSet }
        if (visibleIndices.isEmpty()) return

        val minIdx = (visibleIndices.min() - PREFETCH_BEHIND_POSTS).coerceAtLeast(0)
        val maxIdx = (visibleIndices.max() + PREFETCH_AHEAD_POSTS).coerceAtMost(posts.lastIndex)
        val windowPosts = if (prefetchAllowed) {
            posts.subList(minIdx, maxIdx + 1)
        } else {
            posts.filter {
                it.id in visibleSet
            }
        }
        val windowIds = windowPosts.mapTo(HashSet()) { it.id }

        val toCancel = enrichmentJobs.keys.filter { it !in windowIds }
        for (id in toCancel) {
            enrichmentJobs.remove(id)?.cancel()
        }
        if (toCancel.isNotEmpty()) {
            _uiState.update { current ->
                current.copy(enrichingIds = current.enrichingIds - toCancel.toSet())
            }
        }

        pendingEnrichJob?.cancel()
        pendingEnrichJob = viewModelScope.launch {
            delay(ENRICH_DEBOUNCE_MS)
            val currentState = _uiState.value
            val currentPostsById = currentState.posts.associateBy { it.id }
            val candidates = windowIds.mapNotNull { currentPostsById[it] }.filter { post ->
                (post.coverUrl.isNullOrBlank() || post.imageCountHint == null) &&
                    post.id !in currentState.enrichedIds &&
                    post.id !in currentState.enrichingIds &&
                    !enrichmentJobs.containsKey(post.id)
            }
            if (candidates.isEmpty()) return@launch

            _uiState.update { current ->
                current.copy(enrichingIds = current.enrichingIds + candidates.map { it.id })
            }

            for (post in candidates) {
                val source = sources[post.siteId] ?: activeSource() ?: break
                val priority = RequestPriority.WhileVisible { post.id in visiblePostIds }
                val job = viewModelScope.launch(priority, start = CoroutineStart.LAZY) {
                    try {
                        val result = enrichmentSlots.withPermit {
                            loadWithin(90_000L) { source.fetchPostDetail(post) }
                        }
                        ensureActive()
                        when (result) {
                            is SourceResult.Success -> {
                                val detail = result.data
                                val firstMedia = detail.mediaItems.firstOrNull()
                                val count = maxOf(detail.summary.imageCountHint ?: 0, detail.mediaItems.size)
                                _uiState.update { current ->
                                    val updatedPosts = current.posts.map { item ->
                                        if (item.id == post.id) {
                                            item.withFallbackCover(firstMedia).copy(
                                                imageCountHint = if (detail.gallerySettled == true) {
                                                    detail.mediaItems.size
                                                } else {
                                                    item.imageCountHint ?: count
                                                },
                                            )
                                        } else {
                                            item
                                        }
                                    }
                                    current.copy(
                                        posts = updatedPosts,
                                        enrichingIds = current.enrichingIds - post.id,
                                        enrichedIds = current.enrichedIds + post.id,
                                    )
                                }
                            }
                            is SourceResult.Failure -> {
                                _uiState.update { current ->
                                    current.copy(enrichingIds = current.enrichingIds - post.id)
                                }
                            }
                        }
                    } finally {
                        if (enrichmentJobs.remove(post.id, coroutineContext[Job])) {
                            _uiState.update { it.copy(enrichingIds = it.enrichingIds - post.id) }
                        }
                    }
                }
                enrichmentJobs[post.id] = job
                job.start()
            }
        }
    }

    fun selectBoard(boardKey: String) {
        if (boardKey == activeBoardKey() || boards.none { it.boardKey == boardKey }) return
        boardJob?.cancel()
        cancelAllEnrichments()
        consumedCursors.clear()
        val state = _uiState.value
        _uiState.value =
            FeedUiState(
                selectedSite = state.selectedSite,
                supportedSites = state.supportedSites,
                selectedBoardKey = boardKey,
            )
        loadInitial()
    }

    fun selectSite(siteId: SiteId) {
        if (siteId == _uiState.value.selectedSite || !sources.containsKey(siteId)) return
        boardJob?.cancel()
        cancelAllEnrichments()
        val previous = _uiState.value
        if (previous.posts.isNotEmpty()) {
            savedFeeds[previous.selectedSite] = previous.copy(
                isRefreshing = false,
                isLoadingMore = false,
                enrichingIds = emptySet(),
            )
        }
        val saved = savedFeeds.remove(siteId)
        _uiState.value = saved ?: FeedUiState(selectedSite = siteId, supportedSites = sources.keys)
        if (saved == null) loadInitial()
    }

    private fun cancelAllEnrichments() {
        pendingEnrichJob?.cancel()
        pendingEnrichJob = null
        val jobs = enrichmentJobs.values.toList()
        enrichmentJobs.clear()
        jobs.forEach { it.cancel() }
    }

    companion object {
        private const val PREFETCH_BEHIND_POSTS = 2
        private const val PREFETCH_AHEAD_POSTS = 4
        private const val ENRICH_DEBOUNCE_MS = 150L

        fun factory(
            sources: Map<SiteId, SiteSource>,
            initialSite: SiteId = sources.keys.firstOrNull() ?: SiteId.PTT_BEAUTY,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = FeedViewModel(sources, initialSite) as T
        }

        fun factory(siteSource: SiteSource): ViewModelProvider.Factory = factory(mapOf(siteSource.siteId to siteSource))
    }
}
