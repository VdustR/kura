package com.vdustr.kura.source.dcard

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.CachingSiteSource
import com.vdustr.kura.source.api.RequestPriority
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DcardSexSourceTest {

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun openingAnAlreadyQueuedArchivePromotesItsSharedDocument() = runTest {
        val calls = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val fetcher = DcardRequests({ _, url ->
            val id = url.substringAfterLast('/')
            calls += id
            if (id == "first") release.await()
            WebViewFetchResult.Success("{}")
        }, dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        val source = CachingSiteSource(DcardSexSource(fetcher, DefaultMediaResolver()))
        fun post(id: String) = PostSummary(id, SiteId.DCARD_SEX, "sex", id, "", "https://www.dcard.tw/f/sex/p/$id")
        for (id in listOf("first", "other", "opened")) {
            async(RequestPriority.Background) { source.fetchPostDetail(post(id)) }
        }
        testScheduler.runCurrent()
        val browsing = async { source.fetchPostDetail(post("opened")) }
        testScheduler.runCurrent()
        release.complete(Unit)
        browsing.await()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("first", "opened", "other"), calls)
    }

    @Test
    fun `simultaneous list requests load the document once`() = runTest {
        var requests = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val transport = object : WebViewJsonFetcher {
            override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult {
                requests++
                started.complete(Unit)
                release.await()
                return WebViewFetchResult.Success("[]")
            }
        }
        val source =
            DcardSexSource(
                DcardRequests(
                    transport::fetchJson,
                    dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
                ),
                DefaultMediaResolver(),
            )
        val first = async { source.fetchBoardPosts("sex") }
        started.await()
        val second = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { source.fetchBoardPosts("sex") }
        release.complete(Unit)
        assertEquals(first.await(), second.await())
        assertEquals(1, requests)
    }

    @Test
    fun `fetchBoardPosts parses list and pagination cursor`() = runTest {
        val fetcher = object : WebViewJsonFetcher {
            override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult =
                WebViewFetchResult.Success(
                    """
                    [
                      {
                        "id": 257891234,
                        "title": "Dcard Sample Post",
                        "createdAt": "2026-11-26T12:00:00.000Z",
                        "mediaMeta": [
                          { "url": "https://i.imgur.com/sample1.jpg", "thumbnail": "https://i.imgur.com/thumb.jpg", "width": 800, "height": 1200 }
                        ]
                      }
                    ]
                    """.trimIndent(),
                )
        }
        val source = DcardSexSource(fetcher, DefaultMediaResolver())
        val result = source.fetchBoardPosts("sex")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(1, page.items.size)
        assertEquals("257891234", page.items[0].id)
        assertEquals("257891234", page.nextCursor)
        assertEquals("https://i.imgur.com/thumb.jpg", page.items[0].coverUrl)
        assertEquals(1, page.items[0].imageCountHint)
    }

    @Test
    fun `fetchBoardPosts filters out posts without images while keeping last id cursor`() = runTest {
        val fetcher =
            object : WebViewJsonFetcher {
                override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult =
                    WebViewFetchResult.Success(
                        """
                        [
                          {
                            "id": 1001,
                            "title": "Has Image",
                            "mediaMeta": [{ "url": "https://i.imgur.com/a.jpg" }]
                          },
                          {
                            "id": 1002,
                            "title": "Text Only",
                            "mediaMeta": []
                          }
                        ]
                        """.trimIndent(),
                    )
            }
        val source = DcardSexSource(fetcher, DefaultMediaResolver())
        val result = source.fetchBoardPosts("sex")
        assertTrue(result is SourceResult.Success)
        val page = (result as SourceResult.Success).data
        assertEquals(listOf("1001"), page.items.map { it.id })
        assertEquals("1002", page.nextCursor)
    }

    @Test
    fun `a missing WebView provider is reported separately from verification`() = runTest {
        val fetcher = object : WebViewJsonFetcher {
            override suspend fun fetchJson(pageUrl: String, apiUrl: String) = WebViewFetchResult.Unavailable
        }
        val source = DcardSexSource(fetcher, DefaultMediaResolver())
        assertEquals(SourceResult.Failure(FetchFailure.WebViewUnavailable), source.fetchBoardPosts("sex"))
    }

    @Test
    fun `fetchBoardPosts maps Cloudflare 403 to VerificationRequired`() = runTest {
        val fetcher = object : WebViewJsonFetcher {
            override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult =
                WebViewFetchResult.VerificationRequired(403, "Cloudflare")
        }
        val source = DcardSexSource(fetcher, DefaultMediaResolver())
        val result = source.fetchBoardPosts("sex")
        assertTrue(result is SourceResult.Failure)
        val failure = (result as SourceResult.Failure).error
        assertTrue(failure is FetchFailure.VerificationRequired)
        assertEquals(SiteId.DCARD_SEX, (failure as FetchFailure.VerificationRequired).siteId)
    }

    @Test
    fun `fetchPostDetail resolves mediaMeta items`() = runTest {
        val fetcher = object : WebViewJsonFetcher {
            override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult =
                WebViewFetchResult.Success(
                    """
                    {
                      "id": 257891234,
                      "title": "Dcard Sample Post",
                      "content": "Hello",
                      "mediaMeta": [
                        { "url": "https://i.imgur.com/sample1.jpg", "width": 800, "height": 1200 },
                        { "url": "https://i.imgur.com/sample2.jpg", "width": 800, "height": 1200 }
                      ]
                    }
                    """.trimIndent(),
                )
        }
        val source = DcardSexSource(fetcher, DefaultMediaResolver())
        val summary =
            PostSummary(
                "257891234",
                SiteId.DCARD_SEX,
                "sex",
                "Dcard Sample Post",
                "匿名",
                "https://www.dcard.tw/f/sex/p/257891234",
            )
        val result = source.fetchPostDetail(summary)
        assertTrue(result is SourceResult.Success)
        val detail = (result as SourceResult.Success).data
        assertEquals(2, detail.mediaItems.size)
    }
}
