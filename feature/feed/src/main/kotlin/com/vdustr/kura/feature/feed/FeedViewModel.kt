package com.vdustr.kura.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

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

    private val enrichmentSemaphore = Semaphore(3)
    private val enrichmentJobs = mutableMapOf<String, Job>()
    private var pendingEnrichJob: Job? = null

    private fun activeSource(): SiteSource? = sources[_uiState.value.selectedSite]
    private fun activeBoardKey(): String = activeSource()?.defaultBoards?.firstOrNull()?.boardKey ?: "Beauty"

    init {
        loadInitial()
    }

    fun loadInitial() {
        val source = activeSource() ?: return
        val boardKey = activeBoardKey()
        if (_uiState.value.isLoadingInitial) return
        cancelAllEnrichments()
        _uiState.update {
            it.copy(
                isLoadingInitial = true,
                enrichingIds = emptySet(),
                enrichedIds = emptySet(),
                failure = null,
            )
        }
        viewModelScope.launch {
            when (val result = source.fetchBoardPosts(boardKey = boardKey, cursor = null)) {
                is SourceResult.Success -> {
                    _uiState.update {
                        it.copy(
                            posts = result.data.items,
                            nextCursor = result.data.nextCursor,
                            isLoadingInitial = false,
                            isRefreshing = false,
                            failure = null,
                        )
                    }
                }
                is SourceResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingInitial = false,
                            isRefreshing = false,
                            failure = result.error,
                        )
                    }
                }
            }
        }
    }

    fun refresh() {
        val source = activeSource() ?: return
        val boardKey = activeBoardKey()
        if (_uiState.value.isRefreshing || _uiState.value.isLoadingInitial) return
        cancelAllEnrichments()
        _uiState.update {
            it.copy(
                isRefreshing = true,
                enrichingIds = emptySet(),
                enrichedIds = emptySet(),
                failure = null,
            )
        }
        viewModelScope.launch {
            when (val result = source.fetchBoardPosts(boardKey = boardKey, cursor = null)) {
                is SourceResult.Success -> {
                    _uiState.update {
                        it.copy(
                            posts = result.data.items,
                            nextCursor = result.data.nextCursor,
                            isRefreshing = false,
                            failure = null,
                        )
                    }
                }
                is SourceResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            failure = result.error,
                        )
                    }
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

        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            when (val result = source.fetchBoardPosts(boardKey = boardKey, cursor = cursor)) {
                is SourceResult.Success -> {
                    _uiState.update { current ->
                        val existingIds = current.posts.mapTo(HashSet()) { it.id }
                        val merged = current.posts + result.data.items.filter { it.id !in existingIds }
                        current.copy(
                            posts = merged,
                            nextCursor = result.data.nextCursor,
                            isLoadingMore = false,
                        )
                    }
                }
                is SourceResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            failure = result.error,
                        )
                    }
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
    fun onVisiblePostsChanged(visibleIds: List<String>) {
        if (visibleIds.isEmpty()) return
        val state = _uiState.value
        val posts = state.posts
        if (posts.isEmpty()) return

        val visibleSet = visibleIds.toHashSet()
        val visibleIndices = posts.indices.filter { posts[it].id in visibleSet }
        if (visibleIndices.isEmpty()) return

        val minIdx = (visibleIndices.min() - PREFETCH_BEHIND_POSTS).coerceAtLeast(0)
        val maxIdx = (visibleIndices.max() + PREFETCH_AHEAD_POSTS).coerceAtMost(posts.lastIndex)
        val windowPosts = posts.subList(minIdx, maxIdx + 1)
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
                post.id !in currentState.enrichedIds &&
                    post.id !in currentState.enrichingIds &&
                    !enrichmentJobs.containsKey(post.id)
            }
            if (candidates.isEmpty()) return@launch

            _uiState.update { current ->
                current.copy(enrichingIds = current.enrichingIds + candidates.map { it.id })
            }

            for (post in candidates) {
                val source = activeSource() ?: break
                val job = viewModelScope.launch {
                    try {
                        val result = enrichmentSemaphore.withPermit {
                            source.fetchPostDetail(post)
                        }
                        when (result) {
                            is SourceResult.Success -> {
                                val detail = result.data
                                val firstMedia = detail.mediaItems.firstOrNull()
                                val coverUrl = firstMedia?.url
                                val count = detail.mediaItems.size
                                _uiState.update { current ->
                                    val updatedPosts = current.posts.map { item ->
                                        if (item.id == post.id) {
                                            item.copy(
                                                coverUrl = coverUrl ?: item.coverUrl,
                                                coverFetchViaBrowser = firstMedia?.fetchViaBrowser
                                                    ?: item.coverFetchViaBrowser,
                                                imageCountHint = count,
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
                    } catch (_: CancellationException) {
                        _uiState.update { current ->
                            current.copy(enrichingIds = current.enrichingIds - post.id)
                        }
                    } finally {
                        enrichmentJobs.remove(post.id)
                    }
                }
                enrichmentJobs[post.id] = job
            }
        }
    }

    fun selectSite(siteId: SiteId) {
        if (siteId == _uiState.value.selectedSite || !sources.containsKey(siteId)) return
        cancelAllEnrichments()
        _uiState.update {
            it.copy(
                selectedSite = siteId,
                posts = emptyList(),
                nextCursor = null,
                isLoadingInitial = false,
                isRefreshing = false,
                isLoadingMore = false,
                enrichingIds = emptySet(),
                enrichedIds = emptySet(),
                failure = null,
            )
        }
        loadInitial()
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
