package com.vdustr.kura.source.dcard

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult

class DcardSexSource(
    private val fetcher: WebViewJsonFetcher,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.dcard.tw",
) : SiteSource {

    override val siteId: SiteId = SiteId.DCARD_SEX

    override val defaultBoards: List<Board> = listOf(
        Board(
            siteId = SiteId.DCARD_SEX,
            boardKey = "sex",
            title = "Dcard 西斯",
            isAdult = true,
        ),
    )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
        val board = boardKey.ifBlank { "sex" }
        val pageUrl = "${baseUrl.trimEnd('/')}/f/$board"
        val apiUrl = buildString {
            append("${baseUrl.trimEnd('/')}/service/api/v2/forums/$board/posts?limit=30")
            if (!cursor.isNullOrBlank()) {
                append("&before=$cursor")
            }
        }

        return when (val res = fetcher.fetchJson(pageUrl, apiUrl)) {
            is WebViewFetchResult.Success -> {
                runCatching { DcardSexParser.parsePostList(res.body, board, baseUrl) }
                    .fold(
                        onSuccess = { SourceResult.Success(it) },
                        onFailure = { SourceResult.Failure(FetchFailure.ParseError(it.message ?: "Parse error")) },
                    )
            }
            WebViewFetchResult.Unavailable -> SourceResult.Failure(FetchFailure.WebViewUnavailable)
            is WebViewFetchResult.VerificationRequired -> SourceResult.Failure(
                FetchFailure.VerificationRequired(
                    siteId = siteId,
                    verificationUrl = pageUrl,
                    reason = "Dcard 西斯板需要透過內建瀏覽器完成 Cloudflare 驗證",
                ),
            )
            is WebViewFetchResult.HttpError -> SourceResult.Failure(
                FetchFailure.HttpError(res.statusCode, res.message),
            )
            is WebViewFetchResult.NetworkError -> SourceResult.Failure(
                FetchFailure.NetworkError(res.message),
            )
        }
    }

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        val pageUrl = summary.url.ifBlank { "${baseUrl.trimEnd('/')}/f/${summary.boardKey}/p/${summary.id}" }
        val apiUrl = "${baseUrl.trimEnd('/')}/service/api/v2/posts/${summary.id}"

        return when (val res = fetcher.fetchJson(pageUrl, apiUrl)) {
            is WebViewFetchResult.Success -> {
                runCatching { DcardSexParser.parsePostDetail(res.body, summary, mediaResolver) }
                    .fold(
                        onSuccess = { SourceResult.Success(it) },
                        onFailure = { SourceResult.Failure(FetchFailure.ParseError(it.message ?: "Parse error")) },
                    )
            }
            WebViewFetchResult.Unavailable -> SourceResult.Failure(FetchFailure.WebViewUnavailable)
            is WebViewFetchResult.VerificationRequired -> SourceResult.Failure(
                FetchFailure.VerificationRequired(
                    siteId = siteId,
                    verificationUrl = pageUrl,
                    reason = "Dcard 西斯板需要透過內建瀏覽器完成 Cloudflare 驗證",
                ),
            )
            is WebViewFetchResult.HttpError -> SourceResult.Failure(
                FetchFailure.HttpError(res.statusCode, res.message),
            )
            is WebViewFetchResult.NetworkError -> SourceResult.Failure(
                FetchFailure.NetworkError(res.message),
            )
        }
    }
}
