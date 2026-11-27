package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubSiteSource(override val siteId: SiteId) : SiteSource {
    override val defaultBoards: List<Board> = emptyList()

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        SourceResult.Success(PostPage(emptyList()))

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> =
        SourceResult.Success(PostDetail(summary))
}

class SourceRegistryTest {
    @Test
    fun `registry preserves order wraps sources with CachingSiteSource and exposes map`() {
        val registry =
            SourceRegistry.build {
                register(StubSiteSource(SiteId.PTT_BEAUTY))
                register(StubSiteSource(SiteId.EVERIA))
                register(StubSiteSource(SiteId.V2PH), enableCache = false)
            }

        assertEquals(
            listOf(SiteId.PTT_BEAUTY, SiteId.EVERIA, SiteId.V2PH),
            registry.all.map { it.siteId },
        )
        assertTrue(registry[SiteId.PTT_BEAUTY] is CachingSiteSource)
        assertTrue(registry[SiteId.EVERIA] is CachingSiteSource)
        assertTrue(registry[SiteId.V2PH] is StubSiteSource)
        assertEquals(
            setOf(SiteId.PTT_BEAUTY, SiteId.EVERIA, SiteId.V2PH),
            registry.orderedSiteIds,
        )
    }
}
