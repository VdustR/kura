package com.vdustr.kura.source.misskon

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

class MissKonSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: MissKonSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            MissKonSource(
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
    fun `fetchBoardPosts prefers data-src over svg placeholder and extracts photo count`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <article class="item-list">
                    <div class="post-thumbnail">
                      <a href="$base/sample-misskon-set/">
                        <img src="data:image/svg+xml,%3Csvg%20xmlns='http://www.w3.org/2000/svg'%3E%3C/svg%3E"
                             data-src="https://kul.misskon.com/uploads/cover.webp" />
                      </a>
                    </div>
                    <h2 class="post-box-title">
                      <a href="$base/sample-misskon-set/">Sample Model Set (89 photos)</a>
                    </h2>
                  </article>
                  <a href="$base/page/2/">2</a>
                </body></html>
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("latest")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("sample-misskon-set", page.items[0].id)
        assertEquals("https://kul.misskon.com/uploads/cover.webp", page.items[0].coverUrl)
        assertEquals(89, page.items[0].imageCountHint)
        assertEquals("2", page.nextCursor)
    }

    @Test
    fun `fetchPostDetail aggregates multi-page images and skips svg placeholders`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/sample-misskon-set/"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry">
                    <img src="data:image/svg+xml,placeholder" data-src="https://kul.misskon.com/uploads/1.webp" />
                    <img src="data:image/svg+xml,placeholder" data-src="https://kul.misskon.com/uploads/2.webp" />
                    <img src="https://misskon.com/media/2024/06/dlp1.gif" />
                    <div class="page-link">
                      <a class="post-page-numbers" href="$postUrl/2/">2</a>
                    </div>
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry">
                    <img src="data:image/svg+xml,placeholder" data-src="https://kul.misskon.com/uploads/2.webp" />
                    <img src="data:image/svg+xml,placeholder" data-src="https://kul.misskon.com/uploads/3.webp" />
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary =
            PostSummary("sample-misskon-set", SiteId.MISSKON, "latest", "Sample (89 photos)", "MissKon", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://kul.misskon.com/uploads/1.webp",
                "https://kul.misskon.com/uploads/2.webp",
                "https://kul.misskon.com/uploads/3.webp",
            ),
            detail.mediaItems.map { it.url },
        )
    }
}
