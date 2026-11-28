package com.vdustr.kura.source.everia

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

class EveriaSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: EveriaSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            EveriaSource(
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
    fun `fetchBoardPosts parses rt-grid-item cards and next page cursor`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="rt-grid-item" data-id="286981">
                    <div class="rt-img-holder">
                      <a href="$base/2026/11/27/himari-qupido/">
                        <img src="https://remu.airibox.top/wp-content/uploads/2026/11/GRA11V271_0.webp" alt="Himari" />
                      </a>
                    </div>
                    <h3 class="entry-title">
                      <a href="$base/2026/11/27/himari-qupido/">Himari ひまり – 写真集 「Qupido」</a>
                    </h3>
                  </div>
                  <a href="$base/page/2/">2</a>
                </body></html>
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("latest")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("286981", page.items[0].id)
        assertEquals("Himari ひまり – 写真集 「Qupido」", page.items[0].title)
        assertEquals("https://remu.airibox.top/wp-content/uploads/2026/11/GRA11V271_0.webp", page.items[0].coverUrl)
        assertEquals("2", page.nextCursor)
    }

    @Test
    fun `fetchPostDetail aggregates images across multipage post links`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/2026/11/27/himari-qupido/"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry-content">
                    <figure class="wp-block-image"><img src="https://remu.airibox.top/1.webp" /></figure>
                    <figure class="wp-block-image"><img src="https://remu.airibox.top/2.webp" /></figure>
                  </div>
                  <div class="page-links">
                    <a href="${postUrl}2/" class="post-page-numbers">2</a>
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry-content">
                    <figure class="wp-block-image"><img src="https://remu.airibox.top/3.webp" /></figure>
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary = PostSummary("286981", SiteId.EVERIA, "latest", "Himari", "Everia", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://remu.airibox.top/1.webp",
                "https://remu.airibox.top/2.webp",
                "https://remu.airibox.top/3.webp",
            ),
            detail.mediaItems.map { it.url },
        )
        assertEquals(3, detail.summary.imageCountHint)
    }
}
