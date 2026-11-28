package com.vdustr.kura.source.pornpics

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

class PornPicsSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: PornPicsSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            PornPicsSource(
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
    fun `fetchBoardPosts parses initial HTML tiles and JSON offset pagination`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <ul id="tiles">
                    <li class="thumbwook">
                      <a class="rel-link" href="$base/galleries/sample-japanese-1/" data-gid="82748722">
                        <img src="https://cdni.pornpics.com/460/1/cover.jpg"
                             data-src="https://cdni.pornpics.com/460/1/cover.jpg"
                             alt="Sample Japanese Gallery" />
                      </a>
                    </li>
                  </ul>
                </body></html>
                """.trimIndent(),
            ),
        )

        val page1Result = source.fetchBoardPosts("japanese")
        assertTrue(page1Result is SourceResult.Success)
        val page1 = (page1Result as SourceResult.Success).data
        assertEquals(1, page1.items.size)
        assertEquals("82748722", page1.items[0].id)
        assertEquals("Sample Japanese Gallery", page1.items[0].title)
        assertEquals("https://cdni.pornpics.com/460/1/cover.jpg", page1.items[0].coverUrl)
        assertEquals("1", page1.nextCursor)

        server.enqueue(
            MockResponse().setBody(
                """
                [
                  {
                    "title": "",
                    "desc": "Page 2 Gallery",
                    "g_url": "$base/galleries/page-2-gallery-20497169/",
                    "t_url": "https://cdni.pornpics.com/300/7/cover2.jpg",
                    "t_url_460": "https://cdni.pornpics.com/460/7/cover2.jpg",
                    "gid": 20497169
                  }
                ]
                """.trimIndent(),
            ),
        )

        val page2Result = source.fetchBoardPosts("japanese", cursor = "20")
        assertTrue(page2Result is SourceResult.Success)
        val page2 = (page2Result as SourceResult.Success).data
        assertEquals(1, page2.items.size)
        assertEquals("20497169", page2.items[0].id)
        assertEquals("Page 2 Gallery", page2.items[0].title)
        assertEquals("https://cdni.pornpics.com/460/7/cover2.jpg", page2.items[0].coverUrl)
        assertEquals("21", page2.nextCursor)
    }

    @Test
    fun `fetchPostDetail extracts 1280 full-res gallery images`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val postUrl = "$base/galleries/sample-japanese-1/"
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                  <a href="https://cdni.pornpics.com/1280/1/001.jpg">
                    <img src="https://cdni.pornpics.com/460/1/001.jpg" />
                  </a>
                  <a href="https://cdni.pornpics.com/1280/1/002.jpg">
                    <img src="https://cdni.pornpics.com/460/1/002.jpg" />
                  </a>
                </body></html>
                """.trimIndent(),
            ),
        )

        val summary = PostSummary("82748722", SiteId.PORNPICS, "japanese", "Sample", "PornPics", postUrl)
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(
            listOf(
                "https://cdni.pornpics.com/1280/1/001.jpg",
                "https://cdni.pornpics.com/1280/1/002.jpg",
            ),
            detail.mediaItems.map { it.url },
        )
    }
}
