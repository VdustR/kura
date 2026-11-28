package com.vdustr.kura

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.PostDetailDiskStore
import com.vdustr.kura.source.dcard.WebViewJsonFetcher
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class KuraSourcesTest {
    @Test
    fun `each supported site is registered in default display order without fetching`() {
        val registry = createSourceRegistry(
            okHttpClient = OkHttpClient(),
            mediaResolver = DefaultMediaResolver(),
            webViewBrowserFetcher = object : BrowserPageFetcher {
                override suspend fun extractRenderedPage(url: String, maxWaitMs: Long, jkfImageCount: Int?) =
                    error("Unexpected fetch")
            },
            jsonFetcher = object : WebViewJsonFetcher {
                override suspend fun fetchJson(pageUrl: String, apiUrl: String) = error("Unexpected fetch")
            },
            diskStore = object : PostDetailDiskStore {
                override suspend fun read(key: String) = error("Unexpected read")
                override suspend fun write(key: String, detail: PostDetail) = error("Unexpected write")
            },
            minPushCount = { 0 },
        )

        assertEquals(SiteId.entries.toList(), registry.orderedSiteIds.toList())
    }
}
