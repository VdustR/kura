package com.vdustr.kura.source.buondua

import com.vdustr.kura.core.media.DefaultMediaResolver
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

class BuonduaSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: BuonduaSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            BuonduaSource(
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
    fun `fetchBoardPosts parses items-row cards photo count hint and start cursor`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="items-row" data-id="57875">
                    <div class="item-thumb">
                      <a class="item-link" href="/sample-album-57875">
                        <img src="https://i2.buondua.com/2026/57875/cover.jpeg?sig=abc" />
                      </a>
                    </div>
                    <div class="page-header">
                      <h2><a class="item-link" href="/sample-album-57875">Sample Model (181 photos + 2 videos)</a></h2>
                    </div>
                  </div>
                  <a href="/?start=20">Next</a>
                </body></html>
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("latest")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("57875", page.items[0].id)
        assertEquals("$base/sample-album-57875", page.items[0].url)
        assertEquals("https://i2.buondua.com/2026/57875/cover.jpeg?sig=abc", page.items[0].coverUrl)
        assertEquals(181, page.items[0].imageCountHint)
        assertEquals("20", page.nextCursor)
    }

    @Test
    fun `fetchPostDetail aggregates images across ?page=N links`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/sample-album-57875"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="article-fulltext">
                    <img src="https://i2.buondua.com/2026/57875/001.jpeg?sig=1" />
                    <img src="https://i2.buondua.com/2026/57875/002.jpeg?sig=2" />
                  </div>
                  <a href="/sample-album-57875?page=2">2</a>
                </body></html>
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="article-fulltext">
                    <img src="https://i2.buondua.com/2026/57875/003.jpeg?sig=3" />
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary = PostSummary("57875", SiteId.BUONDUA, "latest", "Sample", "Buondua", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://i2.buondua.com/2026/57875/001.jpeg?sig=1",
                "https://i2.buondua.com/2026/57875/002.jpeg?sig=2",
                "https://i2.buondua.com/2026/57875/003.jpeg?sig=3",
            ),
            detail.mediaItems.map { it.url },
        )
    }
}
