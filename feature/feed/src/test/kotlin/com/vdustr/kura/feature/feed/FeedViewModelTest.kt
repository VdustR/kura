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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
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

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        pages[cursor] ?: SourceResult.Failure(FetchFailure.NetworkError("missing page"))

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
    fun `the supplied cover stays visible while a missing count loads`() = runTest {
        val post =
            PostSummary(
                "a",
                SiteId.V2PH,
                "all",
                "Album",
                "",
                "https://example.org/a",
                coverUrl = "https://example.org/cover.jpg",
                coverFetchViaBrowser = true,
            )
        val complete = post.copy(id = "b", imageCountHint = 12)
        val details = CompletableDeferred<PostDetail>()
        val requested = mutableListOf<String>()
        val source = object : SiteSource by FakeFeedSiteSource(
            mapOf(
                null to SourceResult.Success(PostPage(listOf(post, complete))),
            ),
        ) {
            override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
                requested.add(summary.id)
                return SourceResult.Success(details.await())
            }
        }
        val vm = FeedViewModel(source)
        advanceUntilIdle()
        vm.onVisiblePostsChanged(listOf(post.id, complete.id), prefetchAllowed = false)
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf(post.id), requested)
        assertEquals(listOf(post, complete), vm.uiState.value.posts)
        details.complete(PostDetail(post, mediaItems = listOf(MediaItem("1", "https://example.org/original.jpg"))))
        advanceUntilIdle()
        assertEquals(listOf(post.copy(imageCountHint = 1), complete), vm.uiState.value.posts)
    }

    @Test
    fun `off enriches only visible posts and resumes the window when allowed`() = runTest {
        val posts = (1..4).map {
            PostSummary(it.toString(), SiteId.PTT_BEAUTY, "Beauty", "Post", "a", "https://example.org/$it")
        }
        val source = FakeFeedSiteSource(mapOf(null to SourceResult.Success(PostPage(posts, null))))
        val vm = FeedViewModel(source)
        advanceUntilIdle()
        vm.onVisiblePostsChanged(listOf("1", "3"), prefetchAllowed = false)
        advanceUntilIdle()
        assertEquals(listOf("1", "3"), source.detailCalls)
        vm.onVisiblePostsChanged(listOf("1", "3"), prefetchAllowed = true)
        advanceUntilIdle()
        assertEquals(setOf("1", "2", "3", "4"), source.detailCalls.toSet())
    }

    @Test
    fun `append retries the failed cursor and stops when the site returns an earlier cursor`() = runTest {
        val firstPost = PostSummary("1", SiteId.JKF_CLASSIC_BEAUTY, "1140", "First", "a", "https://jkforum.net/p/1")
        val requests = mutableListOf<String?>()
        val source = object : SiteSource by FakeFeedSiteSource(emptyMap()) {
            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
                requests.add(cursor)
                if (cursor == "B" && requests.count { it == "B" } == 1) {
                    return SourceResult.Failure(FetchFailure.HttpError(429, "Rate limited"))
                }
                val next = if (cursor == "A") "B" else "A"
                return SourceResult.Success(PostPage(if (cursor == null) listOf(firstPost) else emptyList(), next))
            }
        }
        val vm = FeedViewModel(source)
        advanceUntilIdle()
        repeat(2) {
            vm.loadMore()
            advanceUntilIdle()
        }
        assertEquals(listOf(firstPost), vm.uiState.value.posts)
        assertTrue(vm.uiState.value.appendFailed)
        assertEquals("B", vm.uiState.value.nextCursor)
        vm.loadMore()
        advanceUntilIdle()
        assertNull(vm.uiState.value.nextCursor)
        assertEquals(listOf(null, "A", "B", "B"), requests)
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
    fun `a slow previous site cannot replace the selected board with an error`() = runTest {
        val response = CompletableDeferred<Unit>()
        val quick = FakeFeedSiteSource(mapOf(null to SourceResult.Success(PostPage(emptyList(), "next"))))
        val slow = object : SiteSource by quick {
            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
                withContext(NonCancellable) { response.await() }
                return SourceResult.Failure(FetchFailure.NetworkError("previous site failed"))
            }
        }
        val vm = FeedViewModel(mapOf(SiteId.PTT_BEAUTY to slow, SiteId.EVERIA to quick))
        runCurrent()
        vm.selectSite(SiteId.EVERIA)
        runCurrent()
        response.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertEquals("next", vm.uiState.value.nextCursor)
    }

    @Test
    fun `refresh supersedes an older pagination request on the same site`() = runTest {
        val response = CompletableDeferred<Unit>()
        val first = PostSummary("1", SiteId.PTT_BEAUTY, "Beauty", "First", "author", "/1")
        val refreshed = first.copy(id = "2")
        val stale = first.copy(id = "3")
        var firstPageCalls = 0
        val source = object : SiteSource by FakeFeedSiteSource(emptyMap()) {
            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
                if (cursor == null) {
                    val post = if (firstPageCalls++ == 0) first else refreshed
                    return SourceResult.Success(PostPage(listOf(post), "next"))
                }
                withContext(NonCancellable) { response.await() }
                return SourceResult.Success(PostPage(listOf(stale), null))
            }
        }
        val vm = FeedViewModel(source)
        runCurrent()
        vm.loadMore()
        runCurrent()
        vm.refresh()
        runCurrent()
        response.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(refreshed), vm.uiState.value.posts)
        assertFalse(vm.uiState.value.isLoadingMore)
        assertEquals("next", vm.uiState.value.nextCursor)
    }

    @Test
    fun `switching back restores appended posts and their cursor`() = runTest {
        val post = PostSummary("1", SiteId.PTT_BEAUTY, "Beauty", "First", "", "/1")
        val source = FakeFeedSiteSource(
            mapOf(
                null to SourceResult.Success(PostPage(listOf(post), "2")),
                "2" to SourceResult.Success(PostPage(listOf(post.copy(id = "2")), "3")),
            ),
        )
        val vm = FeedViewModel(mapOf(SiteId.PTT_BEAUTY to source, SiteId.EVERIA to source))
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        vm.selectSite(SiteId.EVERIA)
        advanceUntilIdle()
        vm.selectSite(SiteId.PTT_BEAUTY)
        advanceUntilIdle()
        assertEquals(listOf("1", "2"), vm.uiState.value.posts.map { it.id })
        assertEquals("3", vm.uiState.value.nextCursor)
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

            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
                if (!verified) {
                    SourceResult.Failure(
                        FetchFailure.VerificationRequired(SiteId.DCARD_SEX, "https://www.dcard.tw/f/sex", "Cloudflare"),
                    )
                } else {
                    SourceResult.Success(PostPage(listOf(post)))
                }

            override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> =
                SourceResult.Success(PostDetail(summary = summary))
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

            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
                SourceResult.Success(PostPage(posts))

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
