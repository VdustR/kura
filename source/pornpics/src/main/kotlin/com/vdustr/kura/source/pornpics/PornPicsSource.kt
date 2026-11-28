package com.vdustr.kura.source.pornpics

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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

class PornPicsSource(
    private val okHttpClient: OkHttpClient,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.pornpics.com",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SiteSource {

    override val siteId: SiteId = SiteId.PORNPICS

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.PORNPICS,
                boardKey = "japanese",
                title = "PornPics",
                isAdult = true,
            ),
        )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        withContext(ioDispatcher) {
            val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            try {
                val items =
                    if (offset == 0) {
                        val url = "${baseUrl.trimEnd('/')}/japanese/"
                        val html = fetchBody(url)
                        parseHtmlBoardList(Jsoup.parse(html, url))
                    } else {
                        val url = "${baseUrl.trimEnd('/')}/japanese/?limit=$PAGE_SIZE&offset=$offset"
                        val jsonBody = fetchBody(url)
                        parseJsonBoardList(jsonBody)
                    }
                SourceResult.Success(
                    PostPage(
                        items = items,
                        nextCursor = if (items.isNotEmpty()) (offset + items.size).toString() else null,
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
            val html = fetchBody(summary.url)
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

    internal fun parseHtmlBoardList(doc: Document): List<PostSummary> {
        val links = doc.select("ul#tiles li a.rel-link[href*=/galleries/], a.rel-link[href*=/galleries/]")
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (linkEl in links) {
            val postUrl = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (!(postUrl.startsWith("http://") || postUrl.startsWith("https://"))) continue

            val id =
                linkEl.attr("data-gid").trim().ifBlank {
                    postUrl.trimEnd('/').substringAfterLast('/').trim()
                }
            if (id.isBlank() || !seenIds.add(id)) continue

            val imgEl = linkEl.selectFirst("img")
            val title =
                imgEl?.attr("alt")?.trim()?.ifBlank { null }
                    ?: linkEl.attr("title").trim().ifBlank { null }
                    ?: postUrl.trimEnd('/').substringAfterLast('/').replace('-', ' ')

            val coverUrl =
                imgEl
                    ?.let { el -> el.attr("data-src").ifBlank { el.attr("src") } }
                    ?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.PORNPICS,
                    boardKey = "japanese",
                    title = title,
                    author = "PornPics",
                    url = postUrl,
                    coverUrl = coverUrl,
                ),
            )
        }
        return items
    }

    internal fun parseJsonBoardList(jsonBody: String): List<PostSummary> {
        val array = Json.parseToJsonElement(jsonBody).jsonArray
        val seenIds = HashSet<String>()
        val items = mutableListOf<PostSummary>()

        for (element in array) {
            val obj: JsonObject = element.jsonObject
            val postUrl = obj["g_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!(postUrl.startsWith("http://") || postUrl.startsWith("https://"))) continue

            val id =
                obj["gid"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
                    ?: postUrl.trimEnd('/').substringAfterLast('/').trim()
            if (id.isBlank() || !seenIds.add(id)) continue

            val title =
                obj["desc"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
                    ?: obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
                    ?: postUrl.trimEnd('/').substringAfterLast('/').replace('-', ' ')

            val coverUrl =
                obj["t_url_460"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
                    ?: obj["t_url"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }

            items.add(
                PostSummary(
                    id = id,
                    siteId = SiteId.PORNPICS,
                    boardKey = "japanese",
                    title = title,
                    author = "PornPics",
                    url = postUrl,
                    coverUrl = coverUrl,
                ),
            )
        }
        return items
    }

    internal fun extractDetailImages(doc: Document): List<String> {
        val fullRes =
            doc
                .select("a[href*=cdni.pornpics.com/1280/]")
                .mapNotNull { anchor ->
                    val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
                    href.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                }.distinct()
        if (fullRes.isNotEmpty()) return fullRes

        return doc
            .select("a[href*=cdni.pornpics.com/]")
            .mapNotNull { anchor ->
                val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
                val lower = href.lowercase()
                href.takeIf {
                    (it.startsWith("http://") || it.startsWith("https://")) &&
                        IMAGE_EXTENSIONS.any { ext -> lower.endsWith(ext) }
                }
            }.distinct()
    }

    private suspend fun fetchBody(url: String): String {
        val request =
            Request
                .Builder()
                .url(url)
                .header("Accept", "text/html,application/json,*/*")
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
        const val PAGE_SIZE = 20
        val IMAGE_EXTENSIONS = listOf(".jpg", ".jpeg", ".webp", ".png")
    }
}
