package com.vdustr.kura

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.PostDetailDiskStore
import com.vdustr.kura.source.api.RetryAfterCooldown
import com.vdustr.kura.source.dcard.WebViewJsonFetcher
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class KuraSourcesTest {
    @Test
    fun `all V2PH directories start hidden including upgrades with existing visibility preferences`() {
        val directories = SiteId.entries.filter { it.v2phDirectory != null }.toSet()
        assertEquals(18, directories.size)
        assertEquals(18, directories.map { it.v2phDirectory }.distinct().size)
        val wallChildren = SiteId.entries.filter { it.jkfWallChild }.toSet()
        assertEquals(setOf("520", "393", "522", "574", "587", "640"), wallChildren.map { it.jkfBoardId }.toSet())
        assertEquals(directories + wallChildren, resolveHiddenSites(SiteId.entries, emptySet(), emptySet()))
        assertEquals(
            directories + wallChildren - SiteId.JKF_SOCIAL - SiteId.V2PH_TAIWAN + SiteId.EVERIA,
            resolveHiddenSites(SiteId.entries, setOf("EVERIA"), setOf("V2PH_TAIWAN", "JKF_SOCIAL")),
        )
    }

    @Test
    fun `each supported site is registered in default display order without fetching`() {
        val registry = createSourceRegistry(
            okHttpClient = OkHttpClient(),
            mediaResolver = DefaultMediaResolver(),
            webViewBrowserFetcher = object : BrowserPageFetcher {
                override suspend fun extractRenderedPage(url: String, maxWaitMs: Long, collectJkfGallery: Boolean) =
                    error("Unexpected fetch")
            },
            jsonFetcher = object : WebViewJsonFetcher {
                override suspend fun fetchJson(pageUrl: String, apiUrl: String) = error("Unexpected fetch")
            },
            diskStore = object : PostDetailDiskStore {
                override suspend fun read(key: String) = error("Unexpected read")
                override suspend fun write(key: String, detail: PostDetail) = error("Unexpected write")
            },
            jkfBoardCooldown = RetryAfterCooldown("JKF"),
            minPushCount = { 0 },
        )

        val wall = requireNotNull(registry[SiteId.JKF_BEAUTY_WALL])
        assertEquals(SiteId.entries.filter { it.jkfWallChild }, wall.defaultBoards.map { it.siteId })
        assertEquals(SiteId.entries.toList(), registry.orderedSiteIds.toList())
    }
}
