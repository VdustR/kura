package com.vdustr.kura.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class FeedViewModel(
    private val siteSource: SiteSource,
    private val boardKey: String = siteSource.defaultBoards.firstOrNull()?.boardKey ?: "Beauty",
) : ViewModel() {

    private val _uiState = MutableStateFlow(FeedUiState(selectedSite = siteSource.siteId))
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    init {
        loadInitial()
    }

    fun loadInitial() {
        if (_uiState.value.isLoadingInitial) return
        _uiState.update { it.copy(isLoadingInitial = true, failure = null) }
        viewModelScope.launch {
            when (val result = siteSource.fetchBoardPosts(boardKey = boardKey, cursor = null)) {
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
        if (_uiState.value.isRefreshing || _uiState.value.isLoadingInitial) return
        _uiState.update { it.copy(isRefreshing = true, failure = null) }
        viewModelScope.launch {
            when (val result = siteSource.fetchBoardPosts(boardKey = boardKey, cursor = null)) {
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
        val state = _uiState.value
        val cursor = state.nextCursor ?: return
        if (state.isLoadingMore || state.isLoadingInitial || state.isRefreshing) return

        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            when (val result = siteSource.fetchBoardPosts(boardKey = boardKey, cursor = cursor)) {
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

    fun selectSite(siteId: SiteId) {
        _uiState.update { it.copy(selectedSite = siteId) }
    }

    companion object {
        fun factory(siteSource: SiteSource): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return FeedViewModel(siteSource) as T
                }
            }
    }
}
