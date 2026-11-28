package com.vdustr.kura.source.v2ph

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserLink
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.BrowserPageResult
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class V2phSource(
    private val browserPageFetcher: BrowserPageFetcher,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.v2ph.com",
    override val siteId: SiteId = SiteId.V2PH,
) : SiteSource {

    private val directory = siteId.v2phDirectory

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = siteId,
                boardKey = directory ?: "all",
                title = siteId.displayName,
                isAdult = true,
            ),
        )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
        val listing = origin.resolve(directory ?: "/")!!
        val number = cursor?.toIntOrNull() ?: 1
        if (cursor != null && (directory == null || number < 2 || number.toString() != cursor)) {
            return SourceResult.Success(PostPage(emptyList()))
        }
        val url = if (number ==
            1
        ) {
            listing.toString()
        } else {
            listing.newBuilder().addQueryParameter("page", cursor).build().toString()
        }

        return when (val page = browserPageFetcher.extractRenderedPage(url)) {
            BrowserPageResult.Unavailable -> SourceResult.Failure(FetchFailure.WebViewUnavailable)
            is BrowserPageResult.VerificationRequired ->
                SourceResult.Failure(
                    FetchFailure.VerificationRequired(
                        siteId = siteId,
                        verificationUrl = page.url,
                        reason = page.reason,
                    ),
                )
            is BrowserPageResult.Error ->
                SourceResult.Failure(
                    FetchFailure.NetworkError(page.message),
                )
            is BrowserPageResult.Success -> {
                if (page.finalUrl !=
                    url
                ) {
                    return SourceResult.Failure(FetchFailure.ParseError("Unexpected listing redirect"))
                }
                val items = parseAlbumLinks(page.links)
                val next = (number + 1).toString()
                val nextUrl = listing.newBuilder().addQueryParameter("page", next).build().toString()
                val hasNext = directory != null && page.links.any { it.url == nextUrl }
                if (items.isEmpty()) {
                    SourceResult.Failure(
                        FetchFailure.VerificationRequired(
                            siteId = siteId,
                            verificationUrl = url,
                            reason = "未取得相簿列表，可開啟原頁查看網站訊息。",
                        ),
                    )
                } else {
                    SourceResult.Success(
                        PostPage(
                            items = items,
                            nextCursor = next.takeIf { hasNext },
                        ),
                    )
                }
            }
        }
    }

    private val origin = requireNotNull(baseUrl.toHttpUrlOrNull())

    private fun ownsAlbum(url: HttpUrl): Boolean = url.scheme == origin.scheme &&
        url.host == origin.host &&
        url.port == origin.port &&
        url.username.isEmpty() &&
        url.password.isEmpty() &&
        ALBUM_ID_REGEX.matches(url.encodedPath)

    override fun canReuseDetail(summary: PostSummary, detail: PostDetail): Boolean = false

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        val album = summary.url.toHttpUrlOrNull()?.takeIf(::ownsAlbum)
            ?: return SourceResult.Failure(FetchFailure.ParseError("Invalid album URL"))
        fun pageNumber(raw: String): Int? {
            val link = raw.toHttpUrlOrNull() ?: return null
            if (!ownsAlbum(link) ||
                link.encodedPath != album.encodedPath ||
                link.queryParameterNames.any { it != "page" }
            ) {
                return null
            }
            return if (link.query == null) 1 else link.queryParameter("page")?.toIntOrNull()?.takeIf { it > 0 }
        }

        val first =
            pageNumber(summary.url) ?: return SourceResult.Failure(FetchFailure.ParseError("Invalid album page"))
        val pending = sortedMapOf(first to summary.url)
        val restricted = mutableSetOf<Int>()
        val visited = mutableSetOf<Int>()
        val images = sortedMapOf<Int, List<String>>()
        var body = ""
        var inspectionUrl: String? = null
        var encounteredVip = false
        while (pending.isNotEmpty() && visited.size < 500) {
            val number = pending.firstKey()
            val url = pending.remove(number) ?: continue
            visited.add(number)
            when (val page = browserPageFetcher.extractRenderedPage(url, maxWaitMs = 20_000L)) {
                BrowserPageResult.Unavailable -> return SourceResult.Failure(FetchFailure.WebViewUnavailable)
                is BrowserPageResult.Error -> {
                    if (images.values.all {
                            it.isEmpty()
                        }
                    ) {
                        return SourceResult.Failure(FetchFailure.NetworkError(page.message))
                    }
                    inspectionUrl = url
                    break
                }
                is BrowserPageResult.VerificationRequired -> {
                    if (images.values.all { it.isEmpty() }) {
                        return SourceResult.Failure(FetchFailure.VerificationRequired(siteId, url, page.reason))
                    }
                    inspectionUrl = url
                    break
                }
                is BrowserPageResult.Success -> {
                    if (pageNumber(page.finalUrl) != number || (!page.restricted && page.imageUrls.isEmpty())) {
                        inspectionUrl = url
                        break
                    }
                    if (body.isBlank()) body = page.text
                    val covers = page.links.filter { link ->
                        val path = link.url.toHttpUrlOrNull()?.encodedPath
                        path != null && ALBUM_ID_REGEX.matches(path) && pageNumber(link.url) == null
                    }.mapNotNull { it.imageUrl }.toSet()
                    if (page.restricted) {
                        encounteredVip = true
                    } else {
                        images[number] = page.imageUrls.filterNot(covers::contains)
                    }
                    for (link in page.links) {
                        val target = pageNumber(link.url) ?: continue
                        if (link.text.contains("VIP", ignoreCase = true)) {
                            restricted.add(target)
                            pending.remove(target)
                        } else if (target !in visited && target !in restricted) {
                            pending[target] = link.url
                        }
                    }
                }
            }
        }
        val seen = mutableSetOf<String>()
        val media = mutableListOf<MediaItem>()
        for (raw in images.values.flatten()) {
            val item = mediaResolver.resolve(raw, media.size) ?: continue
            if (seen.add(item.url)) media.add(item.copy(id = "${summary.id}-${media.size}", fetchViaBrowser = true))
        }
        if (media.isEmpty()) {
            inspectionUrl?.let {
                return SourceResult.Failure(FetchFailure.VerificationRequired(siteId, it, "未取得相簿圖片，可開啟原頁查看網站訊息。"))
            }
            val reason = if (encounteredVip) "此相簿需要 VIP，目前沒有可讀取的圖片。" else "此相簿沒有可讀取的圖片"
            return SourceResult.Failure(FetchFailure.ParseError(reason))
        }
        return SourceResult.Success(
            PostDetail(
                summary.withFallbackCover(media.first()).copy(imageCountHint = media.size),
                body,
                media,
                inspectionUrl = inspectionUrl,
            ),
        )
    }

    internal fun parseAlbumLinks(links: List<BrowserLink>): List<PostSummary> {
        val grouped = LinkedHashMap<String, MutableList<BrowserLink>>()
        for (link in links) {
            val url = link.url.toHttpUrlOrNull() ?: continue
            if (!ownsAlbum(url)) continue
            val match = ALBUM_ID_REGEX.matchEntire(url.encodedPath) ?: continue
            val albumId = match.groupValues[1]
            grouped.getOrPut(albumId) { mutableListOf() }.add(link)
        }

        return grouped.mapNotNull { (albumId, albumLinks) ->
            val url = albumLinks.first().url
            val title =
                albumLinks.firstNotNullOfOrNull { it.text.takeIf { t -> t.isNotBlank() } } ?: return@mapNotNull null
            val coverUrl = albumLinks.firstNotNullOfOrNull { it.imageUrl?.takeIf { u -> u.isNotBlank() } }
            PostSummary(
                id = albumId,
                siteId = SiteId.V2PH,
                boardKey = "all",
                title = title,
                author = "v2ph",
                url = url,
                coverUrl = coverUrl,
                imageCountHint = albumLinks.firstNotNullOfOrNull { it.imageCount },
                coverFetchViaBrowser = true,
            )
        }
    }

    private companion object {
        val ALBUM_ID_REGEX = Regex("/album/([A-Za-z0-9_-]+)(?:[.]html)?/?")
    }
}
