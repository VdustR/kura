package com.vdustr.kura.source.cosplaytele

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

class CosplayTeleSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://cosplaytele.com",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.COSPLAYTELE

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.COSPLAYTELE,
                boardKey = "latest",
                title = "CosplayTele",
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
            val html = fetchHtml(summary.url)
            val doc = Jsoup.parse(html, summary.url)
            val rawImages = extractDetailImages(doc)

            val mediaItems = mutableListOf<MediaItem>()
            val seenUrls = HashSet<String>()
            for ((idx, raw) in rawImages.withIndex()) {
                val resolved = mediaResolver.resolve(raw, idx) ?: continue
                if (seenUrls.add(resolved.url)) {
                    mediaItems.add(resolved.copy(id = "${summary.id}-${mediaItems.size}"))
                }
            }

            val bodyText = doc.select("div.entry-content blockquote").text().trim()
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
        val cards = doc.select("div.post-item")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (card in cards) {
            val linkEl =
                card.selectFirst("div.box-text a[href]")
                    ?: card.selectFirst("div.box-image a[href]")
                    ?: continue
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (postUrl.isBlank()) continue

            val id = postUrl.trimEnd('/').substringAfterLast('/').trim()
            if (id.isBlank() || !seenIds.add(id)) continue

            val title =
                card.selectFirst("div.box-text h5, div.box-text a")?.text()?.trim()?.ifBlank { null }
                    ?: card.selectFirst("div.box-image a")?.attr("aria-label")?.trim().orEmpty()
            if (title.isBlank()) continue

            val imgEl = card.selectFirst("div.box-image img") ?: card.selectFirst("img")
            val coverUrl =
                imgEl
                    ?.let { el -> el.attr("data-src").ifBlank { el.attr("src") } }
                    ?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

            val countHint = PHOTO_COUNT_REGEX.find(title)?.groupValues?.get(1)?.toIntOrNull()

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.COSPLAYTELE,
                    boardKey = "latest",
                    title = title,
                    author = "CosplayTele",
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
            doc.select("div.entry-content img.attachment-full").ifEmpty {
                doc.select("div.entry-content img")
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
        val PHOTO_COUNT_REGEX = Regex("(\\d+)\\s*photos?", RegexOption.IGNORE_CASE)
        val BLOCKED_HINTS = listOf("avatar", "logo", "favicon", "gravatar", "emoji", "banner", "header")
    }
}
