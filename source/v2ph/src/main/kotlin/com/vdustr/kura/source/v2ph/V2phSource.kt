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

class V2phSource(
    private val browserPageFetcher: BrowserPageFetcher,
    private val mediaResolver: MediaResolver,
    private val baseUrl: String = "https://www.v2ph.com",
) : SiteSource {

    override val siteId: SiteId = SiteId.V2PH

    override val defaultBoards: List<Board> =
        listOf(
            Board(
                siteId = SiteId.V2PH,
                boardKey = "all",
                title = "v2ph",
                isAdult = true,
            ),
        )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
        val pageNum = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val url =
            if (pageNum == 1) {
                "${baseUrl.trimEnd('/')}/category/all"
            } else {
                "${baseUrl.trimEnd('/')}/category/all?page=$pageNum"
            }

        return when (val page = browserPageFetcher.extractRenderedPage(url)) {
            BrowserPageResult.Unavailable -> SourceResult.Failure(FetchFailure.WebViewUnavailable)
            is BrowserPageResult.VerificationRequired ->
                SourceResult.Failure(
                    FetchFailure.VerificationRequired(
                        siteId = SiteId.V2PH,
                        verificationUrl = page.url,
                        reason = page.reason,
                    ),
                )
            is BrowserPageResult.Error ->
                SourceResult.Failure(
                    FetchFailure.NetworkError(page.message),
                )
            is BrowserPageResult.Success -> {
                val items = parseAlbumLinks(page.links)
                if (items.isEmpty()) {
                    SourceResult.Failure(
                        FetchFailure.VerificationRequired(
                            siteId = SiteId.V2PH,
                            verificationUrl = url,
                            reason = "v2ph 需要透過內建瀏覽器完成 Cloudflare 驗證後才能瀏覽相簿",
                        ),
                    )
                } else {
                    val hasNext = page.links.any { it.url.contains("page=${pageNum + 1}") }
                    SourceResult.Success(
                        PostPage(
                            items = items,
                            nextCursor = if (hasNext) (pageNum + 1).toString() else null,
                        ),
                    )
                }
            }
        }
    }

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> =
        when (val page = browserPageFetcher.extractRenderedPage(summary.url)) {
            BrowserPageResult.Unavailable -> SourceResult.Failure(FetchFailure.WebViewUnavailable)
            is BrowserPageResult.VerificationRequired ->
                SourceResult.Failure(
                    FetchFailure.VerificationRequired(
                        siteId = SiteId.V2PH,
                        verificationUrl = summary.url,
                        reason = page.reason,
                    ),
                )
            is BrowserPageResult.Error ->
                SourceResult.Failure(
                    FetchFailure.NetworkError(page.message),
                )
            is BrowserPageResult.Success -> {
                val mediaItems = mutableListOf<MediaItem>()
                val seen = HashSet<String>()
                for ((idx, rawUrl) in page.imageUrls.withIndex()) {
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
                if (mediaItems.isEmpty()) {
                    SourceResult.Failure(
                        FetchFailure.VerificationRequired(
                            siteId = SiteId.V2PH,
                            verificationUrl = summary.url,
                            reason = "v2ph 需要透過內建瀏覽器完成驗證後才能檢視圖片",
                        ),
                    )
                } else {
                    SourceResult.Success(
                        PostDetail(
                            summary =
                            summary.copy(
                                coverUrl = mediaItems.firstOrNull()?.url ?: summary.coverUrl,
                                imageCountHint = mediaItems.size,
                            ),
                            bodyText = page.text,
                            mediaItems = mediaItems,
                        ),
                    )
                }
            }
        }

    internal fun parseAlbumLinks(links: List<BrowserLink>): List<PostSummary> {
        val grouped = LinkedHashMap<String, MutableList<BrowserLink>>()
        for (link in links) {
            val match = ALBUM_ID_REGEX.find(link.url) ?: continue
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
                coverFetchViaBrowser = true,
            )
        }
    }

    private companion object {
        val ALBUM_ID_REGEX = Regex("/album/([A-Za-z0-9]+)")
    }
}
