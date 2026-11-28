package com.vdustr.kura.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.api.loadWithin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ReaderViewModel(
    private val siteSource: SiteSource,
    private val summary: PostSummary,
    private val initialDetail: PostDetail? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ReaderUiState(
            summary = summary,
            detail = initialDetail,
        ),
    )
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    init {
        if (initialDetail == null) {
            loadDetail()
        }
    }

    fun loadDetail() {
        if (initialDetail != null || _uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, failure = null) }
        viewModelScope.launch {
            when (val result = loadWithin(90_000L) { siteSource.fetchPostDetail(summary) }) {
                is SourceResult.Success -> {
                    _uiState.update {
                        it.copy(
                            detail = result.data,
                            isLoading = false,
                            failure = null,
                        )
                    }
                }
                is SourceResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            failure = result.error,
                        )
                    }
                }
            }
        }
    }

    fun toggleGalleryMode() {
        _uiState.update { state ->
            val next = if (state.galleryMode == GalleryMode.WATERFALL) {
                GalleryMode.GRID
            } else {
                GalleryMode.WATERFALL
            }
            state.copy(galleryMode = next)
        }
    }

    fun openViewer(index: Int) {
        _uiState.update {
            it.copy(
                activeViewerIndex = index,
                lastFocusedIndex = index,
            )
        }
    }

    fun onViewerPageChanged(index: Int) {
        _uiState.update {
            it.copy(
                activeViewerIndex = index,
                lastFocusedIndex = index,
            )
        }
    }

    fun dismissViewer() {
        _uiState.update { state ->
            state.copy(
                activeViewerIndex = null,
                lastFocusedIndex = state.activeViewerIndex ?: state.lastFocusedIndex,
            )
        }
    }

    fun retryMediaItem(itemId: String) {
        _uiState.update { state ->
            val currentNonce = state.retryNonces[itemId] ?: 0
            state.copy(retryNonces = state.retryNonces + (itemId to currentNonce + 1))
        }
    }

    companion object {
        fun factory(
            siteSource: SiteSource,
            summary: PostSummary,
            initialDetail: PostDetail? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ReaderViewModel(siteSource, summary, initialDetail) as T
        }
    }
}
