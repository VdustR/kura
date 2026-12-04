package com.vdustr.kura.source.jkf

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.BrowserPageResult
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.RetryAfterCooldown
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.api.useResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException

class JkfSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    override val siteId: SiteId,
    private val boardId: String,
    private val boardTitle: String,
    private val baseUrl: String = "https://jkforum.net",
    private val browserPageFetcher: BrowserPageFetcher? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val boardCooldown: RetryAfterCooldown = RetryAfterCooldown("JKF"),
) : SiteSource {

    private val json = Json { ignoreUnknownKeys = true }

    override val defaultBoards: List<Board> = if (siteId == SiteId.JKF_BEAUTY_WALL) {
        SiteId.entries.filter { it.jkfWallChild }.map {
            Board(it, requireNotNull(it.jkfBoardId), it.displayName, isAdult = false)
        }
    } else {
        listOf(
            Board(
                siteId = siteId,
                boardKey = boardId,
                title = boardTitle,
                isAdult = !siteId.jkfWallChild,
            ),
        )
    }

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        boardCooldown.requestMutex.withLock {
            boardCooldown.message()?.let { return@withLock SourceResult.Failure(FetchFailure.HttpError(429, it)) }
            requestBoardPosts(boardKey, cursor)
        }

    private suspend fun requestBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        withContext(ioDispatcher) {
            val board = defaultBoards.firstOrNull { it.boardKey == boardKey } ?: defaultBoards.first()
            val activeBoard = board.boardKey
            val prefix = if (board.isAdult) "/p" else ""
            val offset = cursor?.toIntOrNull() ?: 0
            val url = "${baseUrl.trimEnd('/')}/api/jkf-forum/v1/Article/$activeBoard" +
                "?Paging.Limit=$PAGE_LIMIT&Paging.Offset=$offset"

            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .build()

                okHttpClient.newCall(request).useResponse { response ->
                    if (response.code == 429) {
                        val message = boardCooldown.record(response.header("Retry-After"))
                        return@withContext SourceResult.Failure(FetchFailure.HttpError(429, message))
                    }
                    val body = response.body?.string().orEmpty()
                    if (response.code == 401 || response.code == 403 || body.contains("\"403000\"")) {
                        return@withContext SourceResult.Failure(
                            FetchFailure.VerificationRequired(
                                siteId = board.siteId,
                                verificationUrl = "${baseUrl.trimEnd('/')}$prefix/forum-$activeBoard-1.html",
                                reason = "${board.title} 需要透過內建瀏覽器完成年齡或帳號驗證",
                            ),
                        )
                    }
                    if (!response.isSuccessful) {
                        return@withContext SourceResult.Failure(
                            FetchFailure.HttpError(response.code, "JKF HTTP ${response.code}"),
                        )
                    }

                    val parsed = json.decodeFromString<JkfListResponse>(body)
                    val articles = parsed.content?.articles.orEmpty()
                    val items = articles.map { dto ->
                        PostSummary(
                            id = dto.id.toString(),
                            siteId = board.siteId,
                            boardKey = activeBoard,
                            title = dto.title,
                            author = dto.creatorName.ifBlank { "-" },
                            url = "${baseUrl.trimEnd('/')}$prefix/thread-${dto.id}-1-1.html",
                            coverUrl = dto.cover?.takeIf {
                                it > 0 && dto.coverType == 1
                            }?.let { "${baseUrl.trimEnd('/')}/attachment/$it" },
                            imageCountHint = dto.imageCount,
                            publishedAtLabel = dto.publishDate?.take(10),
                        )
                    }
                    val nextCursor = if (articles.size >= PAGE_LIMIT) {
                        (offset + articles.size).toString()
                    } else {
                        null
                    }
                    SourceResult.Success(PostPage(items = items, nextCursor = nextCursor))
                }
            } catch (e: IOException) {
                SourceResult.Failure(FetchFailure.NetworkError(e.message ?: "Network error"))
            } catch (e: Exception) {
                SourceResult.Failure(FetchFailure.ParseError(e.message ?: "Parse error"))
            }
        }

    override fun canReuseDetail(summary: PostSummary, detail: PostDetail): Boolean = detail.gallerySettled == true &&
        detail.mediaItems.isNotEmpty() &&
        (summary.imageCountHint ?: 0) <= maxOf(detail.summary.imageCountHint ?: 0, detail.mediaItems.size)

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        val activeBoard = summary.boardKey.ifBlank { boardId }
        val thread = "/thread-${summary.id}-1-1.html"
        val prefix = if (summary.url.substringBefore('?').substringBefore('#') ==
            "${baseUrl.trimEnd('/')}$thread"
        ) {
            ""
        } else {
            "/p"
        }
        val webUrl = "${baseUrl.trimEnd('/')}$prefix$thread"

        if (prefix.isEmpty() && summary.siteId.jkfWallChild) {
            publicGallery(summary, webUrl)?.let { return it }
        }
        if (browserPageFetcher != null) {
            return when (
                val page = browserPageFetcher.extractRenderedPage(
                    webUrl,
                    maxWaitMs = 25_000L,
                    collectJkfGallery = true,
                )
            ) {
                BrowserPageResult.Unavailable -> SourceResult.Failure(FetchFailure.WebViewUnavailable)
                is BrowserPageResult.VerificationRequired -> SourceResult.Failure(
                    FetchFailure.VerificationRequired(
                        siteId = siteId,
                        verificationUrl = webUrl,
                        reason = page.reason,
                    ),
                )
                is BrowserPageResult.Error -> SourceResult.Failure(
                    FetchFailure.NetworkError(page.message),
                )
                is BrowserPageResult.Success -> galleryDetail(summary, page.imageUrls, page.text, page.gallerySettled)
            }
        }

        return withContext(ioDispatcher) {
            val apiUrl = "${baseUrl.trimEnd('/')}/api/jkf-forum/v1/Article/$activeBoard/${summary.id}"
            try {
                val request = Request.Builder()
                    .url(apiUrl)
                    .header("Accept", "application/json")
                    .build()

                okHttpClient.newCall(request).useResponse { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.code == 401 || response.code == 403 || body.contains("\"403000\"")) {
                        return@withContext SourceResult.Failure(
                            FetchFailure.VerificationRequired(
                                siteId = siteId,
                                verificationUrl = webUrl,
                                reason = "$boardTitle 需要透過內建瀏覽器完成驗證後才能檢視文章內容",
                            ),
                        )
                    }
                    if (!response.isSuccessful) {
                        return@withContext SourceResult.Failure(
                            FetchFailure.HttpError(response.code, "JKF HTTP ${response.code}"),
                        )
                    }

                    val parsed = json.decodeFromString<JkfDetailResponse>(body)
                    val article = parsed.content?.article
                        ?: return@withContext SourceResult.Failure(
                            FetchFailure.ParseError("Missing JKF article payload"),
                        )

                    val candidates = mutableListOf<String>()
                    if (article.content.isNotBlank()) {
                        val doc = Jsoup.parse(article.content, baseUrl)
                        for (el in doc.select("img[src], a[href]")) {
                            val raw = if (el.tagName().equals("img", ignoreCase = true)) {
                                el.attr("src")
                            } else {
                                el.attr("href")
                            }.trim()
                            if (raw.startsWith("http://") || raw.startsWith("https://")) {
                                candidates.add(raw)
                            }
                        }
                    }
                    for (media in article.medias) {
                        if (media.source.startsWith("http://") || media.source.startsWith("https://")) {
                            candidates.add(media.source)
                        }
                    }

                    val seen = LinkedHashSet<String>()
                    val mediaItems = mutableListOf<MediaItem>()
                    for ((idx, rawUrl) in candidates.withIndex()) {
                        val resolved = mediaResolver.resolve(rawUrl, idx) ?: continue
                        if (seen.add(resolved.url)) {
                            mediaItems.add(
                                resolved.copy(
                                    id = "${summary.id}-${mediaItems.size}",
                                    fetchViaBrowser = true,
                                ),
                            )
                        }
                    }

                    val cleanText = Jsoup.parse(article.content).text().trim()
                    SourceResult.Success(
                        PostDetail(
                            summary = summary.withFallbackCover(mediaItems.firstOrNull()).copy(
                                imageCountHint = article.imageCount ?: mediaItems.size,
                            ),
                            gallerySettled = true,
                            bodyText = cleanText,
                            mediaItems = mediaItems,
                        ),
                    )
                }
            } catch (e: IOException) {
                SourceResult.Failure(FetchFailure.NetworkError(e.message ?: "Network error"))
            } catch (e: Exception) {
                SourceResult.Failure(FetchFailure.ParseError(e.message ?: "Parse error"))
            }
        }
    }

    private suspend fun galleryDetail(
        summary: PostSummary,
        urls: List<String>,
        text: String,
        settled: Boolean?,
    ): SourceResult<PostDetail> {
        val seen = mutableSetOf<String>()
        val items = buildList {
            for ((idx, url) in urls.withIndex()) {
                val media = mediaResolver.resolve(url, idx) ?: continue
                if (seen.add(media.url)) add(media.copy(id = "${summary.id}-$size", fetchViaBrowser = true))
            }
        }
        if (items.isEmpty()) return SourceResult.Failure(FetchFailure.ParseError("未能從文章取得圖片，可用內建瀏覽器查看原文。"))
        return SourceResult.Success(
            PostDetail(
                summary = summary.withFallbackCover(items.first()).copy(
                    imageCountHint =
                    summary.imageCountHint ?: items.size,
                ),
                bodyText = text,
                mediaItems = items,
                gallerySettled = settled,
            ),
        )
    }

    private suspend fun publicGallery(summary: PostSummary, webUrl: String): SourceResult<PostDetail>? =
        boardCooldown.requestMutex.withLock {
            boardCooldown.message()?.let { return@withLock SourceResult.Failure(FetchFailure.HttpError(429, it)) }
            withContext(ioDispatcher) {
                val origin = baseUrl.trimEnd('/')
                val request = Request.Builder().url("$origin/api/jkf-forum/v1/ArticleThread/${summary.id}")
                    .header("Accept", "application/json").build()
                try {
                    okHttpClient.newCall(request).useResponse { response ->
                        if (response.code == 429) {
                            val notice = boardCooldown.record(response.header("Retry-After"))
                            return@withContext SourceResult.Failure(FetchFailure.HttpError(429, notice))
                        }
                        if (response.code in setOf(401, 403)) {
                            return@withContext SourceResult.Failure(
                                FetchFailure.VerificationRequired(summary.siteId, webUrl, "請在內建瀏覽器確認相簿的瀏覽權限"),
                            )
                        }
                        if (!response.isSuccessful) {
                            return@withContext SourceResult.Failure(
                                FetchFailure.HttpError(response.code, "JKF HTTP ${response.code}"),
                            )
                        }
                        val gallery =
                            parsePublicGallery(response.body?.string().orEmpty(), summary) ?: return@withContext null
                        if (gallery.ids.isEmpty()) {
                            return@withContext SourceResult.Failure(
                                FetchFailure.VerificationRequired(summary.siteId, webUrl, "請在內建瀏覽器查看此相簿"),
                            )
                        }
                        galleryDetail(summary, gallery.ids.map { "$origin/attachment/$it" }, gallery.text, true)
                    }
                } catch (failure: IOException) {
                    SourceResult.Failure(FetchFailure.NetworkError(failure.message ?: "Network error"))
                } catch (failure: kotlinx.serialization.SerializationException) {
                    SourceResult.Failure(FetchFailure.ParseError(failure.message ?: "Invalid gallery"))
                }
            }
        }

    companion object {
        private const val PAGE_LIMIT = 20
    }
}
