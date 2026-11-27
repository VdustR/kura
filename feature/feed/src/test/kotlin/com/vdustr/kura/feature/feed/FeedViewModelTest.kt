package com.vdustr.kura.feature.feed

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeFeedSiteSource(
    private val pages: Map<String?, SourceResult<PostPage>>,
    private val details: Map<String, PostDetail> = emptyMap(),
) : SiteSource {
    override val siteId: SiteId = SiteId.PTT_BEAUTY
    override val defaultBoards: List<Board> = listOf(
        Board(SiteId.PTT_BEAUTY, "Beauty", "PTT 表特"),
    )
    var detailCalls = mutableListOf<String>()

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
        return pages[cursor] ?: SourceResult.Failure(FetchFailure.NetworkError("missing page"))
    }

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        detailCalls.add(summary.id)
        return SourceResult.Success(details[summary.id] ?: PostDetail(summary = summary))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `loads initial page and appends deduplicated next page`() = runTest {
        val p1 = PostSummary("1", SiteId.PTT_BEAUTY, "Beauty", "Post 1", "a", "https://ptt.cc/1")
        val p2 = PostSummary("2", SiteId.PTT_BEAUTY, "Beauty", "Post 2", "b", "https://ptt.cc/2")
        val p3 = PostSummary("3", SiteId.PTT_BEAUTY, "Beauty", "Post 3", "c", "https://ptt.cc/3")

        val source = FakeFeedSiteSource(
            mapOf(
                null to SourceResult.Success(PostPage(listOf(p1, p2), nextCursor = "/cursor2")),
                "/cursor2" to SourceResult.Success(PostPage(listOf(p2, p3), nextCursor = null)),
            ),
        )

        val vm = FeedViewModel(source)
        advanceUntilIdle()
        assertEquals(listOf("1", "2"), vm.uiState.value.posts.map { it.id })
        assertEquals("/cursor2", vm.uiState.value.nextCursor)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), vm.uiState.value.posts.map { it.id })
        assertNull(vm.uiState.value.nextCursor)
    }

    @Test
    fun `enriches visible posts with coverUrl and imageCountHint without duplicate fetches`() = runTest {
        val p1 = PostSummary("1", SiteId.PTT_BEAUTY, "Beauty", "Post 1", "a", "https://ptt.cc/1")
        val source = FakeFeedSiteSource(
            pages = mapOf(null to SourceResult.Success(PostPage(listOf(p1)))),
            details = mapOf(
                "1" to PostDetail(
                    summary = p1,
                    mediaItems = listOf(
                        MediaItem("m0", "https://i.imgur.com/first.jpg"),
                        MediaItem("m1", "https://i.imgur.com/second.jpg"),
                    ),
                ),
            ),
        )

        val vm = FeedViewModel(source)
        advanceUntilIdle()

        vm.onVisiblePostsChanged(listOf("1"))
        advanceUntilIdle()

        val enriched = vm.uiState.value.posts.first()
        assertEquals("https://i.imgur.com/first.jpg", enriched.coverUrl)
        assertEquals(2, enriched.imageCountHint)
        assertEquals(listOf("1"), source.detailCalls)

        // Calling again for already-enriched post should not re-fetch
        vm.onVisiblePostsChanged(listOf("1"))
        advanceUntilIdle()
        assertEquals(listOf("1"), source.detailCalls)
    }

    @Test
    fun `surfaces VerificationRequired failure`() = runTest {
        val source = FakeFeedSiteSource(
            mapOf(
                null to SourceResult.Failure(
                    FetchFailure.VerificationRequired(SiteId.PTT_BEAUTY, "https://www.ptt.cc/ask/over18", "18+"),
                ),
            ),
        )
        val vm = FeedViewModel(source)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.failure is FetchFailure.VerificationRequired)
    }

    @Test
    fun `switching sites while enrichments are in-flight does not throw ConcurrentModificationException`() = runTest {
        val p1 = PostSummary("1", SiteId.PTT_BEAUTY, "Beauty", "Post 1", "a", "https://ptt.cc/1")
        val p2 = PostSummary("2", SiteId.PTT_BEAUTY, "Beauty", "Post 2", "b", "https://ptt.cc/2")
        val jkfPost = PostSummary("10", SiteId.JKF_CLASSIC_BEAUTY, "1140", "JKF 1", "c", "https://jkforum.net/10")

        val pttSource = FakeFeedSiteSource(
            pages = mapOf(null to SourceResult.Success(PostPage(listOf(p1, p2)))),
        )
        val jkfSource = FakeFeedSiteSource(
            pages = mapOf(null to SourceResult.Success(PostPage(listOf(jkfPost)))),
        )

        val vm = FeedViewModel(
            sources = mapOf(
                SiteId.PTT_BEAUTY to pttSource,
                SiteId.JKF_CLASSIC_BEAUTY to jkfSource,
            ),
            initialSite = SiteId.PTT_BEAUTY,
        )
        advanceUntilIdle()

        vm.onVisiblePostsChanged(listOf("1", "2"))
        vm.selectSite(SiteId.JKF_CLASSIC_BEAUTY)
        advanceUntilIdle()

        assertEquals(SiteId.JKF_CLASSIC_BEAUTY, vm.uiState.value.selectedSite)
        assertEquals(listOf("10"), vm.uiState.value.posts.map { it.id })
    }

    @Test
    fun `verification required transitions to loaded posts after refresh`() = runTest {
        var verified = false
        val post = PostSummary("1", SiteId.DCARD_SEX, "sex", "Dcard Post", "匿名", "https://www.dcard.tw/f/sex/p/1")
        val dynamicSource = object : SiteSource {
            override val siteId: SiteId = SiteId.DCARD_SEX
            override val defaultBoards: List<Board> = listOf(Board(SiteId.DCARD_SEX, "sex", "Dcard 西斯"))

            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
                return if (!verified) {
                    SourceResult.Failure(
                        FetchFailure.VerificationRequired(SiteId.DCARD_SEX, "https://www.dcard.tw/f/sex", "Cloudflare"),
                    )
                } else {
                    SourceResult.Success(PostPage(listOf(post)))
                }
            }

            override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
                return SourceResult.Success(PostDetail(summary = summary))
            }
        }

        val vm = FeedViewModel(dynamicSource)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.failure is FetchFailure.VerificationRequired)
        assertTrue(vm.uiState.value.posts.isEmpty())

        verified = true
        vm.refresh()
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertEquals(listOf("1"), vm.uiState.value.posts.map { it.id })
    }

    @Test
    fun `fast scrolling debounces enrichment and skips scrolled-past posts`() = runTest {
        val posts = (1..12).map { i ->
            PostSummary("$i", SiteId.PTT_BEAUTY, "Beauty", "Post $i", "a", "https://ptt.cc/$i")
        }
        val source = FakeFeedSiteSource(
            pages = mapOf(null to SourceResult.Success(PostPage(posts))),
        )

        val vm = FeedViewModel(source)
        advanceUntilIdle()

        vm.onVisiblePostsChanged(listOf("1"))
        advanceTimeBy(50)
        runCurrent()
        assertTrue(source.detailCalls.isEmpty())

        vm.onVisiblePostsChanged(listOf("10"))
        advanceUntilIdle()

        assertFalse("1" in source.detailCalls)
        assertTrue("10" in source.detailCalls)
        assertTrue("8" in source.detailCalls)
    }

    @Test
    fun `scrolling past behind buffer aborts in-flight enrichment immediately while keeping behind offset`() = runTest {
        val posts = (1..12).map { i ->
            PostSummary("$i", SiteId.PTT_BEAUTY, "Beauty", "Post $i", "a", "https://ptt.cc/$i")
        }
        val cancelledIds = mutableListOf<String>()
        val slowSource = object : SiteSource {
            override val siteId: SiteId = SiteId.PTT_BEAUTY
            override val defaultBoards: List<Board> = listOf(Board(SiteId.PTT_BEAUTY, "Beauty", "PTT 表特"))

            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
                return SourceResult.Success(PostPage(posts))
            }

            override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
                try {
                    delay(5_000)
                    return SourceResult.Success(PostDetail(summary = summary))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    cancelledIds.add(summary.id)
                    throw e
                }
            }
        }

        val vm = FeedViewModel(slowSource)
        advanceUntilIdle()

        // Start enrichments for window 1..5 (visible: 1)
        vm.onVisiblePostsChanged(listOf("1"))
        advanceTimeBy(200)
        runCurrent()
        assertTrue("1" in vm.uiState.value.enrichingIds)
        assertTrue("4" in vm.uiState.value.enrichingIds)

        // Scroll to 6 -> window becomes 4..10; "1" is outside -2 behind buffer and must abort immediately,
        // while "4" stays alive inside the -2 behind buffer.
        vm.onVisiblePostsChanged(listOf("6"))
        runCurrent()
        assertTrue("1" in cancelledIds)
        assertFalse("1" in vm.uiState.value.enrichingIds)
        assertFalse("4" in cancelledIds)
        assertTrue("4" in vm.uiState.value.enrichingIds)

        advanceUntilIdle()
    }
}
