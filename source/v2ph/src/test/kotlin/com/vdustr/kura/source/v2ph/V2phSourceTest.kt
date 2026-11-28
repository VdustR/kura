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
    fun `unexpected empty pages preserve earlier photos and offer the failed page`() = runTest {
        val album = "https://www.v2ph.com/album/example.html"
        val calls = mutableListOf<String>()
        val fetcher = object : BrowserPageFetcher {
            override suspend fun extractRenderedPage(
                url: String,
                maxWaitMs: Long,
                collectJkfGallery: Boolean,
            ): BrowserPageResult {
                calls.add(url)
                if (url != album) return BrowserPageResult.Success(url, "", emptyList())
                return BrowserPageResult.Success(
                    url,
                    "",
                    listOf("https://cdn.v2ph.com/photo.jpg"),
                    listOf(BrowserLink("$album?page=2", "2"), BrowserLink("$album?page=3", "3")),
                )
            }
        }
        val source = V2phSource(fetcher, DefaultMediaResolver())
        val summary = PostSummary("example", SiteId.V2PH, "all", "Test", "", album)
        val partial = (source.fetchPostDetail(summary) as SourceResult.Success).data
        assertEquals(1, partial.mediaItems.size)
        assertEquals("$album?page=2", partial.inspectionUrl)
        assertEquals(listOf(album, "$album?page=2"), calls)
        val failed = source.fetchPostDetail(summary.copy(url = "$album?page=2")) as SourceResult.Failure
        assertEquals("$album?page=2", (failed.error as FetchFailure.VerificationRequired).verificationUrl)
    }

    @Test
    fun `an enabled directory only follows its own numbered pages and keeps the album identity`() = runTest {
        val base = "https://www.v2ph.com"
        val listing = "$base/category/magazine"
        val requests = mutableListOf<String>()
        val fetcher = object : BrowserPageFetcher {
            override suspend fun extractRenderedPage(
                url: String,
                maxWaitMs: Long,
                collectJkfGallery: Boolean,
            ): BrowserPageResult {
                requests.add(url)
                val links = listOf(
                    BrowserLink("$base/album/sample.html", "Sample"),
                    BrowserLink("$base/country/japan?page=3", "3"),
                    BrowserLink("$listing?page=2", "2"),
                )
                return BrowserPageResult.Success(url, "", emptyList(), links)
            }
        }
        val source = V2phSource(fetcher, DefaultMediaResolver(), siteId = SiteId.V2PH_MAGAZINE)
        val first = (source.fetchBoardPosts("magazine") as SourceResult.Success).data
        assertEquals(SiteId.V2PH, first.items.single().siteId)
        assertEquals("all", first.items.single().boardKey)
        assertEquals("2", first.nextCursor)
        val last = (source.fetchBoardPosts("magazine", first.nextCursor) as SourceResult.Success).data
        assertEquals(null, last.nextCursor)
        assertEquals(listOf(listing, "$listing?page=2"), requests)
    }

    @Test
    fun `loads linked free pages in order and excludes VIP pages and recommendation covers`() = runTest {
        val album = "https://www.v2ph.com/album/ax58xm4z.html"
        val cover = "https://cdn.v2ph.com/cover.jpg"
        val requests = mutableListOf<String>()
        val fetcher = object : BrowserPageFetcher {
            override suspend fun extractRenderedPage(
                url: String,
                maxWaitMs: Long,
                collectJkfGallery: Boolean,
            ): BrowserPageResult {
                requests.add(url)
                if (url.endsWith("page=8")) return BrowserPageResult.Success(url, "", listOf(cover), restricted = true)
                val n = url.substringAfter("?page=")
                return BrowserPageResult.Success(
                    url,
                    "",
                    listOf("https://cdn.v2ph.com/$n.jpg", cover),
                    listOf(
                        BrowserLink("$album?page=5", "5"),
                        BrowserLink("$album?page=8", "8"),
                        BrowserLink("$album?page=7", "7"),
                        BrowserLink("$album?page=6", "6 VIP"),
                        BrowserLink("$album?page=6", "Next"),
                        BrowserLink("https://www.v2ph.com/album/another.html", "Recommended", cover),
                        BrowserLink("https://example.org/album/ax58xm4z.html?page=8", "8"),
                    ),
                )
            }
        }
        val source = V2phSource(fetcher, DefaultMediaResolver())
        val result = source.fetchPostDetail(PostSummary("ax58xm4z", SiteId.V2PH, "all", "Sample", "", "$album?page=5"))
        assertEquals(listOf("$album?page=5", "$album?page=7", "$album?page=8"), requests)
        assertEquals(
            listOf("5.jpg", "7.jpg"),
            (result as SourceResult.Success).data.mediaItems.map {
                it.url.substringAfterLast('/')
            },
        )
    }

    @Test
    fun `fetchBoardPosts surfaces VerificationRequired on Cloudflare challenge`() = runTest {
        val fakeFetcher =
            object : BrowserPageFetcher {
                override suspend fun extractRenderedPage(
                    url: String,
                    maxWaitMs: Long,
                    collectJkfGallery: Boolean,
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
                    collectJkfGallery: Boolean,
                ): BrowserPageResult = if (url == "https://www.v2ph.com/") {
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
                                imageCount = 42,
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
        assertEquals(42, page.items[0].imageCountHint)
        assertEquals("Sample V2PH Album", page.items[0].title)
        assertEquals(null, page.nextCursor)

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
