package com.vdustr.kura.source.elitebabes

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
import org.jsoup.nodes.Element
import java.io.IOException

class EliteBabesSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.elitebabes.com",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.ELITEBABES

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.ELITEBABES,
                boardKey = "archive",
                title = "EliteBabes",
                isAdult = true,
            ),
        )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        withContext(ioDispatcher) {
            val pageNum = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val url =
                if (pageNum == 1) {
                    "${baseUrl.trimEnd('/')}/archive/"
                } else {
                    "${baseUrl.trimEnd('/')}/archive/page/$pageNum/"
                }
            try {
                val html = fetchHtml(url)
                val doc = Jsoup.parse(html, url)
                val items = parseBoardList(doc)
                val nextPageMarker = "/archive/page/${pageNum + 1}/"
                val hasNext =
                    items.isNotEmpty() &&
                        doc.select("a[href]").any { it.attr("href").contains(nextPageMarker) }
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
            val html = fetchHtml(summary.url)
            val doc = Jsoup.parse(html, summary.url)
            val rawImages = extractDetailImages(doc)

            val mediaItems = mutableListOf<MediaItem>()
            val seenResolved = HashSet<String>()
            rawImages.forEachIndexed { idx, raw ->
                val resolved = mediaResolver.resolve(raw, idx) ?: return@forEachIndexed
                if (seenResolved.add(resolved.url)) {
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
        val cards = doc.select("ul.list-gallery li")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (card in cards) {
            val linkEl = card.selectFirst("figure a[href]") ?: card.selectFirst("a[href]") ?: continue
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (!(postUrl.startsWith("http://") || postUrl.startsWith("https://")) ||
                NON_GALLERY_PREFIXES.any { postUrl.contains(it) }
            ) {
                continue
            }

            val id = postUrl.trimEnd('/').substringAfterLast('/').trim()
            if (id.isBlank() || !seenIds.add(id)) continue

            val imgEl = card.selectFirst("img")
            val title =
                linkEl.attr("title").trim().ifBlank { null }
                    ?: imgEl?.attr("alt")?.trim()?.ifBlank { null }
                    ?: id.replace('-', ' ')

            val coverUrl = imgEl?.let(::extractCoverUrl)

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.ELITEBABES,
                    boardKey = "archive",
                    title = title,
                    author = "EliteBabes",
                    url = postUrl,
                    coverUrl = coverUrl,
                ),
            )
        }
        return items
    }

    internal fun extractDetailImages(doc: Document): List<String> {
        val anchorLinks =
            doc
                .select("ul.list-gallery li a[href]")
                .mapNotNull { anchor ->
                    val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
                    val lower = href.lowercase()
                    href.takeIf {
                        (it.startsWith("http://") || it.startsWith("https://")) &&
                            IMAGE_EXTENSIONS.any { ext -> lower.endsWith(ext) }
                    }
                }.distinct()
        if (anchorLinks.isNotEmpty()) return anchorLinks

        return doc
            .select("ul.list-gallery li img")
            .mapNotNull(::extractCoverUrl)
            .distinct()
    }

    private fun extractCoverUrl(img: Element): String? {
        val srcset = img.attr("srcset").trim()
        if (srcset.isNotBlank()) {
            val candidates =
                srcset
                    .split(',')
                    .mapNotNull { entry ->
                        val parts = entry.trim().split(Regex("\\s+"))
                        val url = parts.firstOrNull()?.trim().orEmpty()
                        val width = parts.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            width to url
                        } else {
                            null
                        }
                    }
            val preferred =
                candidates.firstOrNull { it.first in 600..900 }?.second
                    ?: candidates.maxByOrNull { it.first }?.second
            if (preferred != null) return preferred
        }
        return listOf(img.attr("data-src"), img.attr("src"))
            .map { it.trim() }
            .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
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
        val NON_GALLERY_PREFIXES = listOf("/tag/", "/model/", "/site/", "/leaderboard/")
        val IMAGE_EXTENSIONS = listOf(".jpg", ".jpeg", ".webp", ".png")
    }
}
