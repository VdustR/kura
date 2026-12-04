package com.vdustr.kura.source.fourkhd

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.api.useResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.UUID

class FourKhdSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.4khd.com",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.FOURKHD

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.FOURKHD,
                boardKey = "latest",
                title = "4KHD",
                isAdult = true,
            ),
        )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        withContext(ioDispatcher) {
            val pageNum = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val url =
                if (pageNum == 1) {
                    "${baseUrl.trimEnd('/')}/"
                } else {
                    "${baseUrl.trimEnd('/')}/?query-3-page=$pageNum"
                }
            try {
                val html = fetchHtml(url)
                val doc = Jsoup.parse(html, url)
                val items = parseBoardList(doc)
                val nextPage = (pageNum + 1).toString()
                val hasNext =
                    items.isNotEmpty() &&
                        doc.select("a.page-numbers[href]").any {
                            it.absUrl("href").toHttpUrlOrNull()?.queryParameter("query-3-page") == nextPage
                        }
                SourceResult.Success(
                    PostPage(
                        items = items,
                        nextCursor = if (hasNext) (pageNum + 1).toString() else null,
                    ),
                )
            } catch (e: HttpStatusException) {
                SourceResult.Failure(FetchFailure.HttpError(e.code, "HTTP ${e.code}"))
            } catch (e: IOException) {
                SourceResult.Failure(FetchFailure.NetworkError(e.message ?: "Network error"))
            } catch (e: Exception) {
                SourceResult.Failure(FetchFailure.ParseError(e.message ?: "Parse error"))
            }
        }

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> = withContext(ioDispatcher) {
        try {
            val firstHtml = fetchHtml(summary.url)
            val firstDoc = Jsoup.parse(firstHtml, summary.url)
            val allImageUrls = LinkedHashSet<String>()
            allImageUrls.addAll(extractDetailImages(firstDoc))

            val extraPageUrls = extractExtraPageUrls(firstDoc, summary.url).take(MAX_DETAIL_PAGES - 1)
            for (pageUrl in extraPageUrls) {
                val pageHtml = runCatching { fetchHtml(pageUrl) }.getOrNull() ?: continue
                val pageDoc = Jsoup.parse(pageHtml, pageUrl)
                allImageUrls.addAll(extractDetailImages(pageDoc))
            }

            val mediaItems = mutableListOf<MediaItem>()
            val seenResolved = HashSet<String>()
            allImageUrls.forEachIndexed { idx, raw ->
                val resolved = mediaResolver.resolve(raw, idx) ?: return@forEachIndexed
                if (seenResolved.add(resolved.url)) {
                    mediaItems.add(
                        resolved.copy(id = UUID.nameUUIDFromBytes(resolved.url.toByteArray()).toString()),
                    )
                }
            }

            SourceResult.Success(
                PostDetail(
                    summary =
                    summary.withFallbackCover(mediaItems.firstOrNull()).copy(
                        imageCountHint = mediaItems.size.takeIf { it > 0 } ?: summary.imageCountHint,
                    ),
                    bodyText = "",
                    mediaItems = mediaItems,
                ),
            )
        } catch (e: HttpStatusException) {
            SourceResult.Failure(FetchFailure.HttpError(e.code, "HTTP ${e.code}"))
        } catch (e: IOException) {
            SourceResult.Failure(FetchFailure.NetworkError(e.message ?: "Network error"))
        } catch (e: Exception) {
            SourceResult.Failure(FetchFailure.ParseError(e.message ?: "Parse error"))
        }
    }

    internal fun parseBoardList(doc: Document): List<PostSummary> {
        val cards = doc.select("li.hentry, article")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (card in cards) {
            val linkEl =
                card.selectFirst("figure.wp-block-post-featured-image a[href*=/content/]")
                    ?: card.selectFirst("h2 a[href*=/content/]")
                    ?: card.selectFirst("a[href*=/content/]")
                    ?: continue
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (postUrl.isBlank() || !postUrl.contains("/content/")) continue

            val id = postUrl.trimEnd('/').substringAfterLast('/').removeSuffix(".html").trim()
            if (id.isBlank() || !seenIds.add(id)) continue

            val imgEl = card.selectFirst("figure.wp-block-post-featured-image img") ?: card.selectFirst("img")
            val title =
                card.selectFirst("h2, h3, .wp-block-post-title")?.text()?.trim()?.ifBlank { null }
                    ?: imgEl?.attr("alt")?.trim()?.ifBlank { null }
                    ?: linkEl.attr("title").trim().ifBlank { null }
                    ?: id.replace('-', ' ')

            val coverUrl =
                imgEl
                    ?.let { el -> el.attr("data-src").ifBlank { el.attr("src") } }
                    ?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.FOURKHD,
                    boardKey = "latest",
                    title = title,
                    author = "4KHD",
                    url = postUrl,
                    coverUrl = coverUrl,
                ),
            )
        }
        return items
    }

    internal fun extractDetailImages(doc: Document): List<String> {
        val content = doc.selectFirst(".entry-content, .wp-block-post-content") ?: doc.selectFirst("article") ?: doc
        return content.select("img")
            .mapNotNull { img ->
                val raw = img.attr("data-src").ifBlank { img.attr("src") }.trim()
                val lower = raw.lowercase()
                raw.takeIf {
                    (it.startsWith("http://") || it.startsWith("https://")) &&
                        (lower.contains("pic.4khd.com") || lower.contains("wp.com")) &&
                        BLOCKED_HINTS.none { hint -> lower.contains(hint) }
                }
            }.distinct()
    }

    internal fun extractExtraPageUrls(doc: Document, basePostUrl: String): List<String> {
        val prefix = basePostUrl.trimEnd('/')
        val pageRegex = Regex("^${Regex.escape(prefix)}/(\\d+)/?$")
        return doc
            .select("a[href]")
            .mapNotNull { anchor ->
                val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
                val match = pageRegex.matchEntire(href) ?: return@mapNotNull null
                val pageNum = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                if (pageNum > 1) pageNum to href else null
            }.distinctBy { it.first }
            .sortedBy { it.first }
            .map { it.second }
    }

    private suspend fun fetchHtml(url: String): String {
        val request =
            Request
                .Builder()
                .url(url)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
        okHttpClient.newCall(request).useResponse { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code)
            }
            return response.body?.string().orEmpty()
        }
    }

    private class HttpStatusException(val code: Int) : RuntimeException("HTTP $code")

    private companion object {
        const val MAX_DETAIL_PAGES = 20
        val BLOCKED_HINTS = listOf("avatar", "logo", "favicon", "gravatar", "emoji", "banner", "icon")
    }
}
