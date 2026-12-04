package com.vdustr.kura.source.fourkhd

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

class FourKhdSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: FourKhdSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            FourKhdSource(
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
    fun `fetchBoardPosts parses cards and pagination cursor`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <ul>
                    <li class="hentry">
                      <figure class="wp-block-post-featured-image">
                        <a href="$base/content/sample-album.html">
                          <img src="https://i0.wp.com/pic.4khd.com/cover.jpg" alt="Sample Album" />
                        </a>
                      </figure>
                      <h2 class="wp-block-post-title"><a href="$base/content/sample-album.html">Sample Album</a></h2>
                    </li>
                  </ul>
                  <a class="page-numbers" href="?query-3-page=2&amp;cst">2</a>
                </body></html>
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("latest")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("sample-album", page.items[0].id)
        assertEquals("Sample Album", page.items[0].title)
        assertEquals("https://i0.wp.com/pic.4khd.com/cover.jpg", page.items[0].coverUrl)
        assertEquals("2", page.nextCursor)
        server.enqueue(MockResponse().setBody("<html></html>"))
        val last = source.fetchBoardPosts("latest", page.nextCursor) as SourceResult.Success
        server.takeRequest()
        assertEquals("/?query-3-page=2", server.takeRequest().path)
        assertEquals(null, last.data.nextCursor)
    }

    @Test
    fun `fetchPostDetail aggregates multi-page images and deduplicates`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/content/sample-album.html"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry-content">
                    <p><img src="https://i0.wp.com/pic.4khd.com/1.jpg" /></p>
                    <p><img src="https://i0.wp.com/pic.4khd.com/2.jpg" /></p>
                  </div>
                  <figure><img src="https://i0.wp.com/pic.4khd.com/recommendation.jpg" /></figure>
                    <a href="$postUrl/2">2</a>
                </body></html>
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry-content">
                    <p><img src="https://i0.wp.com/pic.4khd.com/2.jpg" /></p>
                    <p><img src="https://i0.wp.com/pic.4khd.com/3.jpg" /></p>
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary = PostSummary("sample-album", SiteId.FOURKHD, "latest", "Sample Album", "4KHD", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://i0.wp.com/pic.4khd.com/1.jpg",
                "https://i0.wp.com/pic.4khd.com/2.jpg",
                "https://i0.wp.com/pic.4khd.com/3.jpg",
            ),
            detail.mediaItems.map { it.url },
        )
        assertEquals(3, detail.summary.imageCountHint)
    }
}
