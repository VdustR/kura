package com.vdustr.kura.feature.feed

import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId

data class FeedUiState(
    val selectedSite: SiteId = SiteId.PTT_BEAUTY,
    val selectedBoardKey: String? = null,
    val supportedSites: Set<SiteId> = setOf(SiteId.PTT_BEAUTY),
    val posts: List<PostSummary> = emptyList(),
    val nextCursor: String? = null,
    val isLoadingInitial: Boolean = false,
    val isRefreshing: Boolean = false,
    val appendFailed: Boolean = false,
    val isLoadingMore: Boolean = false,
    val enrichingIds: Set<String> = emptySet(),
    val enrichedIds: Set<String> = emptySet(),
    val failure: FetchFailure? = null,
)
