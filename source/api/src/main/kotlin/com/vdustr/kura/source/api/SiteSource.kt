package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId

data class PostPage(val items: List<PostSummary>, val nextCursor: String? = null)

sealed interface SourceResult<out T> {
    data class Success<T>(val data: T) : SourceResult<T>
    data class Failure(val error: FetchFailure) : SourceResult<Nothing>
}

/**
 * Contract implemented by every site adapter (:source:ptt, :source:jkf, :source:dcard).
 */
interface SiteSource {
    val siteId: SiteId
    val defaultBoards: List<Board>

    suspend fun fetchBoardPosts(boardKey: String, cursor: String? = null): SourceResult<PostPage>

    fun canReuseDetail(summary: PostSummary, detail: PostDetail): Boolean = true

    suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail>
}
