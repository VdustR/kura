package com.vdustr.kura.source.dcard

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class DcardDocumentTest {
    @Test
    fun mainDocumentHttpFailureIsNotAnEmptyGallery() = runBlocking {
        val fetcher = com.vdustr.kura.core.network.AndroidWebViewBrowserFetcher(
            InstrumentationRegistry.getInstrumentation().targetContext,
        )
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404).setBody("Gone"))
            server.start()
            val page = fetcher.extractRenderedPage(server.url("/gone").toString(), 1_000L)
            assertTrue(page is com.vdustr.kura.source.api.BrowserPageResult.Error && page.message.contains("404"))
        }
    }

    @Test
    fun imageLimitStopsANewListRequest() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cooldown = com.vdustr.kura.core.network.DcardCooldown()
        val images = com.vdustr.kura.core.network.AndroidWebViewBrowserFetcher(context, cooldown)
        val client = AndroidWebViewJsonFetcher(context, cooldown)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "90"))
            server.start()
            val limit = images.fetchImageBytes(server.url("/image").toString(), "https://www.dcard.tw/f/sex")
            assertTrue((limit as com.vdustr.kura.source.api.BrowserImageResult.Error).message.contains("90"))
            val blocked = client.fetchJson("board", server.url("/list").toString()) as WebViewFetchResult.HttpError
            assertEquals(429, blocked.statusCode)
            assertEquals("/image", server.takeRequest().path)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun documentStatusAndCooldownApplyAcrossReaders() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("dcard_requests", 0).edit().clear().commit()
        val paths = CopyOnWriteArrayList<String>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    paths.add(path)
                    return when (path) {
                        "/list" -> MockResponse().setHeader("Content-Type", "application/json").setBody("[{\"id\":1}]")
                        "/verify" -> MockResponse().setResponseCode(403).setBody("Verify")
                        "/busy" -> MockResponse().setResponseCode(429).setHeader("Retry-After", "120").setBody("Busy")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            server.start()
            val cooldown = com.vdustr.kura.core.network.DcardCooldown.from(context)
            val images = com.vdustr.kura.core.network.AndroidWebViewBrowserFetcher(context, cooldown)
            val client = AndroidWebViewJsonFetcher(context, cooldown)
            val page = server.url("/article").toString()
            val json = client.fetchJson(page, server.url("/list").toString()) as WebViewFetchResult.Success
            assertEquals(1, org.json.JSONArray(json.body).getJSONObject(0).getInt("id"))
            assertTrue(
                client.fetchJson(page, server.url("/verify").toString()) is WebViewFetchResult.VerificationRequired,
            )
            val limited = client.fetchJson(page, server.url("/busy").toString()) as WebViewFetchResult.HttpError
            assertEquals(429, limited.statusCode)
            assertTrue(limited.message.contains("120"))
            val skippedImage = images.fetchImageBytes(server.url("/image").toString(), "https://www.dcard.tw/f/sex")
            assertTrue(skippedImage is com.vdustr.kura.source.api.BrowserImageResult.Error)
            val reopened = AndroidWebViewJsonFetcher(context)
            val blocked = reopened.fetchJson(page, server.url("/another").toString()) as WebViewFetchResult.HttpError
            assertEquals(429, blocked.statusCode)
            assertEquals(listOf("/list", "/verify", "/busy"), paths.filterNot { it == "/favicon.ico" })
        }
    }
}
