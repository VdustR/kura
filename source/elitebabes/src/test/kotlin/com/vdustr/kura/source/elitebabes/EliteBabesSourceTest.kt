package com.vdustr.kura.source.elitebabes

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

class EliteBabesSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: EliteBabesSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            EliteBabesSource(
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
    fun `fetchBoardPosts parses archive cards srcset cover and filters non-gallery links`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <ul class="list-gallery">
                    <li>
                      <figure>
                        <a href="$base/tag/asian/" title="Asian Tag">
                          <img src="https://cdn.elitebabes.com/tag.jpg" />
                        </a>
                      </figure>
                    </li>
                    <li>
                      <figure>
                        <a href="javascript:void(0);">
                          <img src="https://cdn.elitebabes.com/ad.jpg" />
                        </a>
                      </figure>
                    </li>
                    <li>
                      <figure>
                        <a href="$base/sample-gallery-12345/" title="Sample Gallery Title">
                          <img alt="Sample Gallery Title"
                               srcset="https://cdn.elitebabes.com/1200.jpg 1200w, https://cdn.elitebabes.com/800.jpg 800w, https://cdn.elitebabes.com/400.jpg 400w" />
                        </a>
                      </figure>
                    </li>
                  </ul>
                  <a href="$base/archive/page/2/">2</a>
                </body></html>
                """.trimIndent(),
            ),
        )

        val result = source.fetchBoardPosts("archive")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("sample-gallery-12345", page.items[0].id)
        assertEquals("Sample Gallery Title", page.items[0].title)
        assertEquals("https://cdn.elitebabes.com/800.jpg", page.items[0].coverUrl)
        assertEquals("2", page.nextCursor)
    }

    @Test
    fun `fetchPostDetail extracts full-res gallery image links`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/sample-gallery-12345/"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <ul class="list-gallery">
                    <li><figure><a href="https://cdn.elitebabes.com/content/1/01.jpg"><img src="https://cdn.elitebabes.com/content/1/thumb_01.jpg" /></a></figure></li>
                    <li><figure><a href="https://cdn.elitebabes.com/content/1/02.jpg"><img src="https://cdn.elitebabes.com/content/1/thumb_02.jpg" /></a></figure></li>
                  </ul>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary = PostSummary("sample-gallery-12345", SiteId.ELITEBABES, "archive", "Sample", "EliteBabes", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://cdn.elitebabes.com/content/1/01.jpg",
                "https://cdn.elitebabes.com/content/1/02.jpg",
            ),
            detail.mediaItems.map { it.url },
        )
    }
}
