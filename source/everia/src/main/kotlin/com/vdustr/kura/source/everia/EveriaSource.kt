package com.vdustr.kura.source.everia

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

class EveriaSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://everia.club",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.EVERIA

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.EVERIA,
                boardKey = "latest",
                title = "Everia",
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
                    "${baseUrl.trimEnd('/')}/page/$pageNum/"
                }
            try {
                val html = fetchHtml(url)
                val doc = Jsoup.parse(html, url)
                val items = parseBoardList(doc)
                val nextPageUrl = "${baseUrl.trimEnd('/')}/page/${pageNum + 1}/"
                val hasNext =
                    items.isNotEmpty() &&
                        doc.select("a[href]").any {
                            it.absUrl("href") == nextPageUrl ||
                                it.attr("href").contains("/page/${pageNum + 1}/")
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

            val pageUrls = LinkedHashSet<String>()
            pageUrls.add(summary.url)
            firstDoc
                .select("div.page-links a.post-page-numbers[href]")
                .mapNotNull { el -> el.absUrl("href").takeIf { it.isNotBlank() } }
                .take(MAX_DETAIL_PAGES - 1)
                .forEach { pageUrls.add(it) }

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

            val bodyText = firstDoc.select("div.entry-content p, div.entry p").text().trim()
            SourceResult.Success(
                PostDetail(
                    summary =
                    summary.copy(
                        coverUrl = mediaItems.firstOrNull()?.url ?: summary.coverUrl,
                        imageCountHint = mediaItems.size.takeIf { it > 0 } ?: summary.imageCountHint,
                    ),
                    bodyText = bodyText,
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
        val cards = doc.select("div.rt-grid-item")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (card in cards) {
            val linkEl =
                card.selectFirst("h3.entry-title a[href]")
                    ?: card.selectFirst("div.rt-img-holder a[href]")
                    ?: continue
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (postUrl.isBlank()) continue

            val id =
                card.attr("data-id").trim().ifBlank {
                    postUrl.trimEnd('/').substringAfterLast('/')
                }
            if (!seenIds.add(id)) continue

            val title = linkEl.text().trim().ifBlank {
                card.selectFirst("img")?.attr("alt")?.trim().orEmpty()
            }
            if (title.isBlank()) continue

            val imgEl = card.selectFirst("div.rt-img-holder img") ?: card.selectFirst("img")
            val coverUrl =
                imgEl
                    ?.let { el ->
                        el.attr("data-src").ifBlank {
                            el.attr("data-lazy-src").ifBlank { el.attr("src") }
                        }
                    }?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.EVERIA,
                    boardKey = "latest",
                    title = title,
                    author = "Everia",
                    url = postUrl,
                    coverUrl = coverUrl,
                ),
            )
        }
        return items
    }

    internal fun extractDetailImages(doc: Document): List<String> {
        val imageElements =
            doc.select("figure.wp-block-image img").ifEmpty {
                doc.select("div.entry-content img, div.entry img")
            }
        return imageElements
            .mapNotNull { img ->
                val raw =
                    img.attr("data-src").ifBlank {
                        img.attr("data-lazy-src").ifBlank { img.attr("src") }
                    }.trim()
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
        const val MAX_DETAIL_PAGES = 12
        val BLOCKED_HINTS = listOf("avatar", "logo", "favicon", "gravatar", "emoji", "spinner")
    }
}
