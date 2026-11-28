package com.vdustr.kura.source.jkf

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.BrowserPageResult
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JkfSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var source: JkfSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = JkfSource(
            okHttpClient = OkHttpClient(),
            mediaResolver = DefaultMediaResolver(),
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardId = "1140",
            boardTitle = "JKF 經典美圖",
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetchBoardPosts parses JKF list JSON and imageCountHint`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "content": {
                    "articles": [
                      {
                        "id": 799508782611835,
                        "boardId": 1140,
                        "title": "Sample Beauty Set",
                        "cover": 14567890321,
                        "coverType": 1,
                        "imageCount": 30,
                        "creatorName": "BandJames",
                        "publishDate": "2026-11-26T16:33:38+00:00"
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("1140")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("799508782611835", page.items[0].id)
        assertEquals(server.url("/attachment/14567890321").toString(), page.items[0].coverUrl)
        assertEquals(30, page.items[0].imageCountHint)
        assertEquals("2026-11-26", page.items[0].publishedAtLabel)
    }

    @Test
    fun `fetchPostDetail maps HTTP 403000 to VerificationRequired`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"code": "403000", "message": "Forbidden."}"""),
        )

        val summary = PostSummary(
            id = "799508782611835",
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardKey = "1140",
            title = "Sample",
            author = "BandJames",
            url = "https://jkforum.net/board/1140/article/799508782611835",
        )
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Failure)
        val error = (result as SourceResult.Failure).error
        assertTrue(error is FetchFailure.VerificationRequired)
        assertEquals(SiteId.JKF_CLASSIC_BEAUTY, (error as FetchFailure.VerificationRequired).siteId)
    }

    @Test
    fun `fetchPostDetail extracts media from HTML content when authorized`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "content": {
                    "article": {
                      "id": 799508782611835,
                      "boardId": 1140,
                      "title": "Sample",
                      "content": "<p>Text</p><img src=\"https://i.imgur.com/abc123.jpg\" />",
                      "imageCount": 1
                    }
                  }
                }
                """.trimIndent(),
            ),
        )

        val summary = PostSummary(
            id = "799508782611835",
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardKey = "1140",
            title = "Sample",
            author = "BandJames",
            url = "https://jkforum.net/board/1140/article/799508782611835",
        )
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(1, detail.mediaItems.size)
        assertEquals("https://i.imgur.com/abc123.jpg", detail.mediaItems[0].url)
    }

    @Test
    fun `fetchPostDetail uses BrowserPageFetcher and marks media fetchViaBrowser`() = runTest {
        val fakeFetcher = object : BrowserPageFetcher {
            override suspend fun extractRenderedPage(
                url: String,
                maxWaitMs: Long,
                collectJkfGallery: Boolean,
            ): BrowserPageResult = BrowserPageResult.Success(
                finalUrl = url,
                text = "JKF body",
                imageUrls = listOf("https://cdn1.mymyatt.net/photo1.jpg"),
            )
        }
        val browserJkfSource = JkfSource(
            okHttpClient = OkHttpClient(),
            mediaResolver = DefaultMediaResolver(),
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardId = "1140",
            boardTitle = "JKF 經典美圖",
            browserPageFetcher = fakeFetcher,
        )
        val summary = PostSummary(
            id = "799508782611835",
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardKey = "1140",
            title = "Sample",
            author = "BandJames",
            url = "https://jkforum.net/p/thread-799508782611835-1-1.html",
        )
        val result = browserJkfSource.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(1, detail.mediaItems.size)
        assertTrue(detail.mediaItems[0].fetchViaBrowser)
        assertEquals("https://cdn1.mymyatt.net/photo1.jpg", detail.mediaItems[0].url)
    }

    @Test
    fun `retries partial galleries and reuses settled bodies below the list estimate`() = runTest {
        val summary =
            PostSummary(
                "1",
                SiteId.JKF_COOL_PHOTO,
                "234",
                "Unrelated title [999P]",
                "Author",
                "https://example.org",
                imageCountHint = 18,
            )
        var fetches = 0
        val browser = object : BrowserPageFetcher {
            override suspend fun extractRenderedPage(
                url: String,
                maxWaitMs: Long,
                collectJkfGallery: Boolean,
            ): BrowserPageResult {
                assertTrue(collectJkfGallery)
                fetches++
                val count = if (fetches == 1) 15 else 17
                return BrowserPageResult.Success(
                    url,
                    "",
                    (1..count).map { "https://jkforum.net/attachment/$it" },
                    gallerySettled = fetches > 1,
                )
            }
        }
        val adapter =
            JkfSource(
                OkHttpClient(),
                DefaultMediaResolver(),
                summary.siteId,
                "234",
                "Sample",
                browserPageFetcher = browser,
            )
        var saved = com.vdustr.kura.core.model.PostDetail(summary)
        val store = object : com.vdustr.kura.source.api.PostDetailDiskStore {
            override suspend fun read(key: String) = saved
            override suspend fun write(key: String, detail: com.vdustr.kura.core.model.PostDetail) {
                saved = detail
            }
        }
        val cached = com.vdustr.kura.source.api.CachingSiteSource(adapter, diskStore = store)
        for (count in listOf(15, 17, 17)) {
            val result = cached.fetchPostDetail(summary) as SourceResult.Success
            assertEquals(count, result.data.mediaItems.size)
        }
        assertEquals(17, saved.mediaItems.size)
        assertTrue(saved.gallerySettled == true)
        assertEquals(2, fetches)
    }

    @Test
    fun `fetchPostDetail keeps extensionless jkf attachment urls from BrowserPageFetcher`() = runTest {
        val fakeFetcher = object : BrowserPageFetcher {
            override suspend fun extractRenderedPage(
                url: String,
                maxWaitMs: Long,
                collectJkfGallery: Boolean,
            ): BrowserPageResult = BrowserPageResult.Success(
                finalUrl = url,
                text = "JKF body",
                imageUrls = listOf("https://jkforum.net/attachment/169841208220210"),
            )
        }
        val browserJkfSource = JkfSource(
            okHttpClient = OkHttpClient(),
            mediaResolver = DefaultMediaResolver(),
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardId = "1140",
            boardTitle = "JKF 經典美圖",
            browserPageFetcher = fakeFetcher,
        )
        val summary = PostSummary(
            id = "799508465007797",
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardKey = "1140",
            title = "Sample",
            author = "BandJames",
            url = "https://jkforum.net/p/thread-799508465007797-1-1.html",
        )
        val result = browserJkfSource.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(1, detail.mediaItems.size)
        assertTrue(detail.mediaItems[0].fetchViaBrowser)
        assertEquals("https://jkforum.net/attachment/169841208220210", detail.mediaItems[0].url)
    }
}
