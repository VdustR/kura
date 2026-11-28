package com.vdustr.kura.source.buondua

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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

class BuonduaSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://buondua.com",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.BUONDUA

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.BUONDUA,
                boardKey = "latest",
                title = "Buondua",
                isAdult = true,
            ),
        )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        withContext(ioDispatcher) {
            val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val url =
                if (offset == 0) {
                    "${baseUrl.trimEnd('/')}/"
                } else {
                    "${baseUrl.trimEnd('/')}/?start=$offset"
                }
            try {
                val html = fetchHtml(url)
                val doc = Jsoup.parse(html, url)
                val items = parseBoardList(doc)
                val nextStart = offset + PAGE_STEP
                val hasNext =
                    items.isNotEmpty() &&
                        doc.select("a[href]").any { it.attr("href").contains("start=$nextStart") }
                SourceResult.Success(
                    PostPage(
                        items = items,
                        nextCursor = if (hasNext) nextStart.toString() else null,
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

            val pageUrls = LinkedHashSet<String>()
            pageUrls.add(summary.url)
            firstDoc
                .select("a[href*=?page=]")
                .mapNotNull { el ->
                    val abs = el.absUrl("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val pageNum = PAGE_QUERY_REGEX.find(abs)?.groupValues?.get(1)?.toIntOrNull()
                    if (pageNum != null && pageNum > 1) pageNum to abs else null
                }.distinctBy { it.first }
                .sortedBy { it.first }
                .take(MAX_DETAIL_PAGES - 1)
                .forEach { (_, pageUrl) -> pageUrls.add(pageUrl) }

            val rawImageUrls = LinkedHashSet<String>()
            extractDetailImages(firstDoc).forEach { rawImageUrls.add(it) }

            for (extraPageUrl in pageUrls.drop(1)) {
                val pageHtml = runCatching { fetchHtml(extraPageUrl) }.getOrNull() ?: continue
                val pageDoc = Jsoup.parse(pageHtml, extraPageUrl)
                extractDetailImages(pageDoc).forEach { rawImageUrls.add(it) }
            }

            val mediaItems = mutableListOf<MediaItem>()
            val seenUrls = HashSet<String>()
            for ((idx, raw) in rawImageUrls.withIndex()) {
                val resolved = mediaResolver.resolve(raw, idx) ?: continue
                if (seenUrls.add(resolved.url)) {
                    mediaItems.add(resolved.copy(id = "${summary.id}-${mediaItems.size}"))
                }
            }

            SourceResult.Success(
                PostDetail(
                    summary =
                    summary.copy(
                        coverUrl = mediaItems.firstOrNull()?.url ?: summary.coverUrl,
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
        val cards = doc.select("div.items-row")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (card in cards) {
            val linkEl =
                card.selectFirst("div.page-header h2 a.item-link[href]")
                    ?: card.selectFirst("a.item-link[href]")
                    ?: continue
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (postUrl.isBlank()) continue

            val id =
                card.attr("data-id").trim().ifBlank {
                    postUrl.substringAfterLast('-').trim()
                }
            if (id.isBlank() || !seenIds.add(id)) continue

            val title = linkEl.text().trim()
            if (title.isBlank()) continue

            val imgEl = card.selectFirst("div.item-thumb img") ?: card.selectFirst("img")
            val coverUrl =
                imgEl
                    ?.let { el -> el.attr("data-src").ifBlank { el.attr("src") } }
                    ?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

            val countHint = PHOTO_COUNT_REGEX.find(title)?.groupValues?.get(1)?.toIntOrNull()

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.BUONDUA,
                    boardKey = "latest",
                    title = title,
                    author = "Buondua",
                    url = postUrl,
                    coverUrl = coverUrl,
                    imageCountHint = countHint,
                ),
            )
        }
        return items
    }

    internal fun extractDetailImages(doc: Document): List<String> {
        val imgs =
            doc.select("div.article-fulltext img").ifEmpty {
                doc.select("img").filter { img ->
                    img.parents().none { it.hasClass("items-row") }
                }
            }
        return imgs
            .mapNotNull { img ->
                val raw = img.attr("data-src").ifBlank { img.attr("src") }.trim()
                raw.takeIf {
                    (it.startsWith("http://") || it.startsWith("https://")) &&
                        BLOCKED_HINTS.none { hint -> it.lowercase().contains(hint) }
                }
            }.distinct()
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
        const val PAGE_STEP = 20
        const val MAX_DETAIL_PAGES = 15
        val PHOTO_COUNT_REGEX = Regex("\\((\\d+)\\s*photos?", RegexOption.IGNORE_CASE)
        val PAGE_QUERY_REGEX = Regex("[?&]page=(\\d+)")
        val BLOCKED_HINTS = listOf("avatar", "logo", "favicon", "gravatar", "emoji", "spinner")
    }
}
