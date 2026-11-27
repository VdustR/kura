package com.vdustr.kura.feature.feed

import com.vdustr.kura.core.model.Board
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeFeedSiteSource(
    private val pages: Map<String?, SourceResult<PostPage>>,
) : SiteSource {
    override val siteId: SiteId = SiteId.PTT_BEAUTY
    override val defaultBoards: List<Board> = listOf(
        Board(SiteId.PTT_BEAUTY, "Beauty", "PTT 表特"),
    )

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> {
        return pages[cursor] ?: SourceResult.Failure(FetchFailure.NetworkError("missing page"))
    }

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> {
        return SourceResult.Success(PostDetail(summary = summary))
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
}
