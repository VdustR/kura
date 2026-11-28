package com.vdustr.kura.feature.reader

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

private class FakeReaderSiteSource(private val detail: PostDetail) : SiteSource {
    override val siteId: SiteId = SiteId.PTT_BEAUTY
    override val defaultBoards: List<Board> = emptyList()

    override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
        SourceResult.Success(PostPage(emptyList()))

    override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> = SourceResult.Success(detail)
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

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
    fun `a stalled or failed source releases the loading state and can retry`() = runTest {
        val summary = PostSummary("album", SiteId.V2PH, "all", "Album", "", "https://www.v2ph.com/album/a")
        var attempt = 0
        val source = object : SiteSource by FakeReaderSiteSource(PostDetail(summary)) {
            override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> = when (++attempt) {
                1 -> kotlinx.coroutines.awaitCancellation()
                2 -> throw IllegalStateException("Unexpected response")
                else -> SourceResult.Success(PostDetail(summary))
            }
        }
        val vm = ReaderViewModel(source, summary)
        repeat(2) {
            advanceUntilIdle()
            assertEquals(false, vm.uiState.value.isLoading)
            assertTrue(vm.uiState.value.failure is FetchFailure.NetworkError)
            vm.loadDetail()
        }
        advanceUntilIdle()
        assertEquals(PostDetail(summary), vm.uiState.value.detail)
    }

    @Test
    fun `reloading a vault entry retains its local detail`() = runTest {
        val summary = PostSummary("id", SiteId.PTT_BEAUTY, "Beauty", "Title", "", "/post")
        val local = PostDetail(summary, mediaItems = listOf(MediaItem("image", "file:///vault/image.jpg")))
        val remote = PostDetail(summary, mediaItems = listOf(MediaItem("image", "https://example.com/image.jpg")))
        val vm = ReaderViewModel(FakeReaderSiteSource(remote), summary, local)
        vm.loadDetail()
        advanceUntilIdle()
        assertEquals(local, vm.uiState.value.detail)
    }

    @Test
    fun `gallery mode toggle, viewer index sync, and per-item retry nonce work`() = runTest {
        val summary = PostSummary("1", SiteId.PTT_BEAUTY, "Beauty", "Title", "author", "https://ptt.cc/1")
        val media = listOf(
            MediaItem(id = "m0", url = "https://i.imgur.com/a.jpg"),
            MediaItem(id = "m1", url = "https://i.imgur.com/b.jpg"),
            MediaItem(id = "m2", url = "https://i.imgur.com/c.jpg"),
        )
        val vm = ReaderViewModel(FakeReaderSiteSource(PostDetail(summary, mediaItems = media)), summary)
        advanceUntilIdle()

        assertEquals(GalleryMode.WATERFALL, vm.uiState.value.galleryMode)
        vm.toggleGalleryMode()
        assertEquals(GalleryMode.GRID, vm.uiState.value.galleryMode)

        vm.openViewer(0)
        assertEquals(0, vm.uiState.value.activeViewerIndex)
        vm.onViewerPageChanged(2)
        assertEquals(2, vm.uiState.value.activeViewerIndex)
        assertEquals(2, vm.uiState.value.lastFocusedIndex)

        vm.dismissViewer()
        assertNull(vm.uiState.value.activeViewerIndex)
        assertEquals(2, vm.uiState.value.lastFocusedIndex)

        vm.retryMediaItem("m1")
        assertEquals(1, vm.uiState.value.retryNonces["m1"])
    }

    @Test
    fun `reader VerificationRequired transitions to loaded detail after loadDetail retry`() = runTest {
        var verified = false
        val summary =
            PostSummary("1", SiteId.JKF_CLASSIC_BEAUTY, "1140", "JKF Title", "author", "https://jkforum.net/1")
        val media = listOf(MediaItem(id = "m0", url = "https://i.imgur.com/a.jpg"))
        val dynamicSource = object : SiteSource {
            override val siteId: SiteId = SiteId.JKF_CLASSIC_BEAUTY
            override val defaultBoards: List<Board> = emptyList()

            override suspend fun fetchBoardPosts(boardKey: String, cursor: String?): SourceResult<PostPage> =
                SourceResult.Success(PostPage(emptyList()))

            override suspend fun fetchPostDetail(summary: PostSummary): SourceResult<PostDetail> = if (!verified) {
                SourceResult.Failure(
                    FetchFailure.VerificationRequired(SiteId.JKF_CLASSIC_BEAUTY, summary.url, "403000"),
                )
            } else {
                SourceResult.Success(PostDetail(summary = summary, mediaItems = media))
            }
        }

        val vm = ReaderViewModel(dynamicSource, summary)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.failure is FetchFailure.VerificationRequired)

        verified = true
        vm.loadDetail()
        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.failure)
        assertEquals(1, vm.uiState.value.detail?.mediaItems?.size)
    }
}
