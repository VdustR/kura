package com.vdustr.kura.source.ptt

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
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

class PttBeautySourceTest {

    private lateinit var server: MockWebServer
    private lateinit var source: PttBeautySource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = PttBeautySource(
            okHttpClient = OkHttpClient(),
            mediaResolver = DefaultMediaResolver(),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetchBoardPosts sends over18 cookie and parses page`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                <div class="btn-group btn-group-paging">
                    <a class="btn wide" href="/bbs/Beauty/index4000.html">&lsaquo; 上頁</a>
                </div>
                <div class="r-list-container">
                    <div class="r-ent">
                        <div class="title"><a href="/bbs/Beauty/M.123.A.456.html">[正妹] A</a></div>
                        <div class="meta"><div class="author">user1</div><div class="date">11/26</div></div>
                    </div>
                </div>
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("Beauty")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("/bbs/Beauty/index4000.html", page.nextCursor)

        val req = server.takeRequest()
        assertEquals("/bbs/Beauty/index.html", req.path)
        assertTrue(req.getHeader("Cookie")?.contains("over18=1") == true)
    }

    @Test
    fun `fetchBoardPosts returns VerificationRequired when redirected to over18 gate`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/ask/over18?from=%2Fbbs%2FBeauty%2Findex.html"),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    "<form action=\"/ask/over18\" method=\"post\"><button name=\"yes\" value=\"yes\">Yes</button></form>",
                ),
        )

        val result = source.fetchBoardPosts("Beauty")
        assertTrue(result is SourceResult.Failure)
        val failure = (result as SourceResult.Failure).error
        assertTrue(failure is FetchFailure.VerificationRequired)
        assertEquals(SiteId.PTT_BEAUTY, (failure as FetchFailure.VerificationRequired).siteId)
    }

    @Test
    fun `fetchPostDetail maps HTTP 500 to HttpError`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Server error"))

        val summary = PostSummary(
            id = "M.123.A.456",
            siteId = SiteId.PTT_BEAUTY,
            boardKey = "Beauty",
            title = "[正妹] A",
            author = "user1",
            url = "/bbs/Beauty/M.123.A.456.html",
        )
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Failure)
        val failure = (result as SourceResult.Failure).error
        assertEquals(FetchFailure.HttpError(500, "PTT HTTP 500"), failure)
    }
}
