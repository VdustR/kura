package com.vdustr.kura.source.ptt

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class PttBeautySource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.ptt.cc",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val minPushCountProvider: () -> Int = { DEFAULT_MIN_PUSH_COUNT },
) : SiteSource {

    override val siteId: SiteId = SiteId.PTT_BEAUTY

    override val defaultBoards: List<Board> = listOf(
        Board(
            siteId = SiteId.PTT_BEAUTY,
            boardKey = "Beauty",
            title = "PTT 表特",
            isAdult = true,
        ),
    )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
        val minPush = minPushCountProvider().coerceAtLeast(0)
        var currentCursor = cursor
        val accumulated = mutableListOf<PostSummary>()
        val seenIds = HashSet<String>()
        var pagesFetched = 0

        while (pagesFetched < MAX_FILTER_PAGES) {
            val targetUrl =
                if (currentCursor != null) {
                    PttBeautyParser.resolveUrl(baseUrl, currentCursor)
                } else {
                    "${baseUrl.trimEnd('/')}/bbs/$boardKey/index.html"
                }

            val pageResult =
                fetchHtml(targetUrl) { finalUrl, html ->
                    if (PttBeautyParser.isOver18Gate(finalUrl, html)) {
                        SourceResult.Failure(
                            FetchFailure.VerificationRequired(
                                siteId = siteId,
                                verificationUrl = targetUrl,
                                reason = "PTT 表特板需要完成 18 歲年齡確認",
                            ),
                        )
                    } else {
                        SourceResult.Success(PttBeautyParser.parseBoardPage(html, boardKey, baseUrl))
                    }
                }

            when (pageResult) {
                is SourceResult.Failure -> return if (accumulated.isEmpty()) {
                    pageResult
                } else {
                    SourceResult.Success(PostPage(items = accumulated, nextCursor = currentCursor))
                }
                is SourceResult.Success -> {
                    val parsed = pageResult.data
                    val filtered =
                        if (minPush <= 0) {
                            parsed.items
                        } else {
                            parsed.items.filter { (it.pushCount ?: 0) >= minPush }
                        }
                    for (item in filtered) {
                        if (seenIds.add(item.id)) {
                            accumulated.add(item)
                        }
                    }
                    currentCursor = parsed.nextCursor
                    pagesFetched++
                    if (minPush <= 0 || accumulated.size >= MIN_FILTERED_ITEMS || currentCursor == null) {
                        return SourceResult.Success(PostPage(items = accumulated, nextCursor = currentCursor))
                    }
                }
            }
        }
        return SourceResult.Success(PostPage(items = accumulated, nextCursor = currentCursor))
    }

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        val targetUrl = PttBeautyParser.resolveUrl(baseUrl, summary.url)
        return fetchHtml(targetUrl) { finalUrl, html ->
            if (PttBeautyParser.isOver18Gate(finalUrl, html)) {
                SourceResult.Failure(
                    FetchFailure.VerificationRequired(
                        siteId = siteId,
                        verificationUrl = targetUrl,
                        reason = "PTT 表特板需要完成 18 歲年齡確認",
                    ),
                )
            } else {
                SourceResult.Success(PttBeautyParser.parsePostDetail(html, summary, mediaResolver))
            }
        }
    }

    private suspend fun <T> fetchHtml(
        targetUrl: String,
        onSuccess: suspend (finalUrl: String, html: String) -> SourceResult<T>,
    ): SourceResult<T> = withContext(ioDispatcher) {
        try {
            val httpUrl = targetUrl.toHttpUrl()
            val existingCookies = okHttpClient.cookieJar.loadForRequest(httpUrl)
            val requestBuilder = Request.Builder().url(httpUrl)
            if (existingCookies.none { it.name == "over18" }) {
                val merged = (existingCookies.map { "${it.name}=${it.value}" } + "over18=1")
                    .joinToString("; ")
                requestBuilder.header("Cookie", merged)
            }

            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                val finalUrl = response.request.url.toString()
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext SourceResult.Failure(
                        FetchFailure.HttpError(
                            statusCode = response.code,
                            message = "PTT HTTP ${response.code}",
                        ),
                    )
                }
                onSuccess(finalUrl, body)
            }
        } catch (e: IOException) {
            SourceResult.Failure(FetchFailure.NetworkError(e.message ?: "Network error"))
        } catch (e: Exception) {
            SourceResult.Failure(FetchFailure.ParseError(e.message ?: "Parse error"))
        }
    }

    companion object {
        const val DEFAULT_MIN_PUSH_COUNT = 50
        private const val MAX_FILTER_PAGES = 5
        private const val MIN_FILTERED_ITEMS = 8
    }
}
