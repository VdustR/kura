package com.vdustr.kura.source.cosplaytele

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

class CosplayTeleSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: CosplayTeleSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            CosplayTeleSource(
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
    fun `fetchBoardPosts parses post-item cards and next page cursor`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="col post-item">
                    <div class="box-image">
                      <a href="$base/castorice-4/" aria-label="Tiny Asa cosplay Castorice 82 photos">
                        <img src="https://cosplaytele.com/wp-content/uploads/2025/08/cover.webp" />
                      </a>
                    </div>
                    <div class="box-text">
                      <h5 class="post-title"><a href="$base/castorice-4/">Tiny Asa cosplay Castorice (82 photos)</a></h5>
                    </div>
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
        assertEquals("castorice-4", page.items[0].id)
        assertEquals("https://cosplaytele.com/wp-content/uploads/2025/08/cover.webp", page.items[0].coverUrl)
        assertEquals(82, page.items[0].imageCountHint)
        assertEquals("2", page.nextCursor)
    }

    @Test
    fun `fetchPostDetail extracts entry-content full images`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/castorice-4/"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <div class="entry-content">
                    <img class="attachment-full" src="https://cosplaytele.com/wp-content/uploads/2025/08/1.webp" />
                    <img class="attachment-full" src="https://cosplaytele.com/wp-content/uploads/2025/08/2.webp" />
                  </div>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary = PostSummary("castorice-4", SiteId.COSPLAYTELE, "latest", "Castorice", "CosplayTele", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://cosplaytele.com/wp-content/uploads/2025/08/1.webp",
                "https://cosplaytele.com/wp-content/uploads/2025/08/2.webp",
            ),
            detail.mediaItems.map { it.url },
        )
    }
}
