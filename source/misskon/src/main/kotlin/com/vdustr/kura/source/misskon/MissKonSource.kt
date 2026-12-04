package com.vdustr.kura.source.misskon

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.model.isGalleryMedia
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
import java.util.UUID

class MissKonSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://misskon.com",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.MISSKON

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.MISSKON,
                boardKey = "latest",
                title = "MissKon",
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
                val nextPageMarker = "/page/${pageNum + 1}/"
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
        val cards = doc.select("article.item-list, article")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (card in cards) {
            val linkEl =
                card.selectFirst("h2.post-box-title a[href]")
                    ?: card.selectFirst("div.post-thumbnail a[href]")
                    ?: continue
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (postUrl.isBlank()) continue

            val id = postUrl.trimEnd('/').substringAfterLast('/').trim()
            if (id.isBlank() || !seenIds.add(id)) continue

            val title =
                card.selectFirst("h2.post-box-title a")?.text()?.trim()?.ifBlank { null }
                    ?: linkEl.text().trim().ifBlank { null }
                    ?: card.selectFirst("div.post-thumbnail img")?.attr("alt")?.trim()?.ifBlank { null }
                    ?: continue

            val imgEl = card.selectFirst("div.post-thumbnail img") ?: card.selectFirst("img")
            val coverUrl = imgEl?.let(::resolveImgUrl)
            val countHint = PHOTO_COUNT_REGEX.find(title)?.groupValues?.get(1)?.toIntOrNull()

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.MISSKON,
                    boardKey = "latest",
                    title = title,
                    author = "MissKon",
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
            doc.select("div.entry img, div.entry-content img").ifEmpty {
                doc.select("article img")
            }
        return imgs
            .mapNotNull(::resolveImgUrl)
            .filter { url ->
                val lower = url.lowercase()
                isGalleryMedia(siteId, url) &&
                    BLOCKED_HINTS.none { hint -> lower.contains(hint) }
            }.distinct()
    }

    internal fun extractExtraPageUrls(doc: Document, basePostUrl: String): List<String> {
        val normalizedBase = basePostUrl.trimEnd('/')
        return doc
            .select("div.page-link a.post-page-numbers[href], a.post-page-numbers[href]")
            .mapNotNull { anchor ->
                val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
                href.takeIf {
                    (it.startsWith("http://") || it.startsWith("https://")) &&
                        it.trimEnd('/') != normalizedBase
                }
            }.distinct()
    }

    private fun resolveImgUrl(img: Element): String? {
        val candidates =
            listOf(
                img.attr("data-src"),
                img.attr("data-lazy-src"),
                img.attr("src"),
            )
        return candidates
            .map { it.trim() }
            .firstOrNull { (it.startsWith("http://") || it.startsWith("https://")) && !it.startsWith("data:") }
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
        val PHOTO_COUNT_REGEX = Regex("(\\d+)\\s*photos?", RegexOption.IGNORE_CASE)
        val BLOCKED_HINTS = listOf("avatar", "logo", "favicon", "gravatar", "emoji", "banner", "icon")
    }
}
