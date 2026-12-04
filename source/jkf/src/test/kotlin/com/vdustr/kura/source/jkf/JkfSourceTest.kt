package com.vdustr.kura.source.jkf

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.BrowserPageResult
import com.vdustr.kura.source.api.RetryAfterCooldown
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
    fun `directory entries keep the child archive identity and public thread URL`() = runTest {
        val wall = JkfSource(
            OkHttpClient(),
            DefaultMediaResolver(),
            SiteId.JKF_BEAUTY_WALL,
            "573",
            "JKF 美女牆",
            baseUrl = server.url("/").toString(),
        )
        for (child in wall.defaultBoards) {
            server.enqueue(MockResponse().setBody("""{"content":{"articles":[{"id":123}]}}"""))
            val page = wall.fetchBoardPosts(child.boardKey, "20") as SourceResult.Success
            assertEquals(
                "/api/jkf-forum/v1/Article/${child.boardKey}?Paging.Limit=20&Paging.Offset=20",
                server.takeRequest().path,
            )
            val post = page.data.items.single()
            assertEquals(child.siteId, post.siteId)
            assertEquals(child.boardKey, post.boardKey)
            assertEquals(server.url("/thread-123-1-1.html").toString(), post.url)
        }
    }

    @Test
    fun `rate limited append blocks both boards until the same cursor can be retried`() = runTest {
        var time = 1_000L
        var deadline = 0L
        fun restoreCooldown() = RetryAfterCooldown("JKF", deadline, { deadline = it }, { time })
        var cooldown = restoreCooldown()
        fun board(site: SiteId, id: String) = JkfSource(
            OkHttpClient(),
            DefaultMediaResolver(),
            site,
            id,
            "JKF",
            baseUrl = server.url("/").toString(),
            boardCooldown = cooldown,
        )
        val classic = board(SiteId.JKF_CLASSIC_BEAUTY, "1140")
        val cool = board(SiteId.JKF_COOL_PHOTO, "234")
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "3"))
        server.enqueue(MockResponse().setBody("""{"content":{"articles":[]}}"""))

        assertEquals(
            FetchFailure.HttpError(429, "JKF 請求過於頻繁，請在 3 秒後重試。"),
            (classic.fetchBoardPosts("1140", "20") as SourceResult.Failure).error,
        )
        cooldown = restoreCooldown()
        val reopened = board(SiteId.JKF_CLASSIC_BEAUTY, "1140")
        time += 2_999
        for (result in listOf(reopened.fetchBoardPosts("1140", "20"), cool.fetchBoardPosts("234"))) {
            assertEquals(
                FetchFailure.HttpError(429, "JKF 請求過於頻繁，請在 1 秒後重試。"),
                (result as SourceResult.Failure).error,
            )
        }
        assertEquals(1, server.requestCount)
        time++
        assertTrue(reopened.fetchBoardPosts("1140", "20") is SourceResult.Success)
        val expected = "/api/jkf-forum/v1/Article/1140?Paging.Limit=20&Paging.Offset=20"
        assertEquals(expected, server.takeRequest().path)
        assertEquals(expected, server.takeRequest().path)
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
