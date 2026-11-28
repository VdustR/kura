package com.vdustr.kura.source.v2ph

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserLink
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.BrowserPageResult
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V2phSourceTest {
    @Test
    fun `fetchBoardPosts surfaces VerificationRequired on Cloudflare challenge`() = runTest {
        val fakeFetcher =
            object : BrowserPageFetcher {
                override suspend fun extractRenderedPage(
                    url: String,
                    maxWaitMs: Long,
                    jkfImageCount: Int?,
                ): BrowserPageResult = BrowserPageResult.VerificationRequired(
                    url = url,
                    reason = "Cloudflare",
                )
            }
        val source = V2phSource(fakeFetcher, DefaultMediaResolver())
        val result = source.fetchBoardPosts("all")
        assertTrue(result is SourceResult.Failure)
        assertTrue((result as SourceResult.Failure).error is FetchFailure.VerificationRequired)
    }

    @Test
    fun `fetchBoardPosts parses album links and fetchPostDetail marks media fetchViaBrowser`() = runTest {
        val fakeFetcher =
            object : BrowserPageFetcher {
                override suspend fun extractRenderedPage(
                    url: String,
                    maxWaitMs: Long,
                    jkfImageCount: Int?,
                ): BrowserPageResult = if (url.contains("/category/all")) {
                    BrowserPageResult.Success(
                        finalUrl = url,
                        text = "",
                        imageUrls = emptyList(),
                        links =
                        listOf(
                            BrowserLink(
                                url = "https://www.v2ph.com/album/abc123.html",
                                text = "Sample V2PH Album",
                                imageUrl = "https://cdn.v2ph.com/cover.jpg",
                            ),
                            BrowserLink(
                                url = "https://www.v2ph.com/category/all?page=2",
                                text = "2",
                            ),
                        ),
                    )
                } else {
                    BrowserPageResult.Success(
                        finalUrl = url,
                        text = "Album body",
                        imageUrls =
                        listOf(
                            "https://cdn.v2ph.com/001.jpg",
                            "https://cdn.v2ph.com/002.jpg",
                        ),
                    )
                }
            }

        val source = V2phSource(fakeFetcher, DefaultMediaResolver())
        val boardResult = source.fetchBoardPosts("all")
        assertTrue(boardResult is SourceResult.Success)
        val page = (boardResult as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("abc123", page.items[0].id)
        assertEquals("Sample V2PH Album", page.items[0].title)
        assertEquals("2", page.nextCursor)

        val detailResult =
            source.fetchPostDetail(
                PostSummary(
                    "abc123",
                    SiteId.V2PH,
                    "all",
                    "Sample V2PH Album",
                    "v2ph",
                    "https://www.v2ph.com/album/abc123.html",
                ),
            )
        assertTrue(detailResult is SourceResult.Success)
        val detail = (detailResult as SourceResult.Success).data
        assertEquals(2, detail.mediaItems.size)
        assertTrue(detail.mediaItems.all { it.fetchViaBrowser })
    }
}
