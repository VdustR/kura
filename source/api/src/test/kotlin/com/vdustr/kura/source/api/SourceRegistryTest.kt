package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    fun `duplicate site registration fails before replacing the first source`() {
        val builder = SourceRegistry.Builder()
        val source = StubSiteSource(SiteId.PTT_BEAUTY)
        builder.register(source, enableCache = false)
        assertThrows(IllegalArgumentException::class.java) {
            builder.register(StubSiteSource(SiteId.PTT_BEAUTY))
        }
        assertEquals(listOf(source), builder.build().all)
    }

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

    @Test
    fun `CachingSiteSource reads from and writes to PostDetailDiskStore`() = runBlocking {
        var delegateCalls = 0
        val delegate =
            object : SiteSource {
                override val siteId: SiteId = SiteId.V2PH
                override val defaultBoards: List<Board> = emptyList()

                override suspend fun fetchBoardPosts(boardKey: String, cursor: String?) =
                    SourceResult.Success(PostPage(emptyList()))

                override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
                    delegateCalls++
                    return SourceResult.Success(
                        PostDetail(
                            summary = summary,
                            mediaItems = listOf(
                                MediaItem("m0", "https://cdn.v2ph.com/001.jpg", fetchViaBrowser = true),
                            ),
                        ),
                    )
                }
            }

        val diskBacking = mutableMapOf<String, PostDetail>()
        val diskStore =
            object : PostDetailDiskStore {
                override suspend fun read(key: String): PostDetail? = diskBacking[key]

                override suspend fun write(key: String, detail: PostDetail) {
                    diskBacking[key] = detail
                }
            }

        val summary = PostSummary("a1", SiteId.V2PH, "all", "Album", "v2ph", "https://www.v2ph.com/album/a1.html")
        val firstInstance = CachingSiteSource(delegate, diskStore = diskStore)
        val firstResult = firstInstance.fetchPostDetail(summary)
        assertTrue(firstResult is SourceResult.Success)
        assertEquals(1, delegateCalls)
        assertEquals(1, diskBacking.size)

        // Second fresh CachingSiteSource simulates app restart: memory cache empty, hits diskStore!
        val secondInstance = CachingSiteSource(delegate, diskStore = diskStore)
        val secondResult = secondInstance.fetchPostDetail(summary)
        assertTrue(secondResult is SourceResult.Success)
        assertEquals(1, delegateCalls)
        assertEquals("https://cdn.v2ph.com/001.jpg", (secondResult as SourceResult.Success).data.mediaItems[0].url)
    }
}
