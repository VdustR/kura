package com.vdustr.kura.feature.reader

import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary

enum class GalleryMode {
    WATERFALL,
    GRID,
}

data class ReaderUiState(
    val summary: PostSummary,
    val detail: PostDetail? = null,
    val isLoading: Boolean = false,
    val failure: FetchFailure? = null,
    val galleryMode: GalleryMode = GalleryMode.WATERFALL,
    val activeViewerIndex: Int? = null,
    val lastFocusedIndex: Int = 0,
    val retryNonces: Map<String, Int> = emptyMap(),
)
