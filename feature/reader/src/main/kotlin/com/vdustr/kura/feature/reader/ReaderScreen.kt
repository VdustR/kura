package com.vdustr.kura.feature.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.RefererPolicyInterceptor
import com.vdustr.kura.core.prefetch.NoOpVaultMediaLocator
import com.vdustr.kura.core.prefetch.SmartPrefetcher
import com.vdustr.kura.core.prefetch.VaultMediaLocator
import com.vdustr.kura.core.ui.MediaPlaceholder
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import kotlin.math.abs
import kotlin.math.roundToInt

private val HairlineDivider = Color(0xFF252932)

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
    onOpenInWebView: (url: String, title: String, reason: String) -> Unit,
    modifier: Modifier = Modifier,
    prefetchAllowed: Boolean = true,
    onOpenSettings: () -> Unit,
    smartPrefetcher: SmartPrefetcher? = null,
    vaultMediaLocator: VaultMediaLocator = NoOpVaultMediaLocator,
    isOfflineVault: Boolean = false,
    archiveProgress: Pair<Int, Int>? = null,
    archiveActive: Boolean = false,
    archiveStatus: String = "",
    onCachePending: (() -> Unit)? = null,
    cachePending: Boolean = false,
    onSaveImage: ((MediaItem) -> Unit)? = null,
    onArchivePost: ((PostDetail) -> Unit)? = null,
    isReverseHorizontal: Boolean = false,
    onToggleReverseHorizontal: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val waterfallListState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val mediaItems = uiState.detail?.mediaItems.orEmpty()

    LaunchedEffect(prefetchAllowed, uiState.lastFocusedIndex, mediaItems.size) {
        if (prefetchAllowed && !isOfflineVault && mediaItems.isNotEmpty()) {
            smartPrefetcher?.prefetchReaderWindow(
                scope = this,
                siteId = uiState.summary.siteId,
                postId = uiState.summary.id,
                currentIndex = uiState.lastFocusedIndex,
                items = mediaItems,
                sourceOrigin = uiState.summary.url,
            )
        }
    }

    // Keep Gallery scroll position synchronized whenever Gallery is shown or mode/focus changes
    LaunchedEffect(uiState.galleryMode, uiState.lastFocusedIndex, uiState.activeViewerIndex) {
        if (mediaItems.isNotEmpty() && uiState.activeViewerIndex == null) {
            val target = uiState.lastFocusedIndex.coerceIn(0, mediaItems.lastIndex)
            if (uiState.galleryMode == GalleryMode.WATERFALL) {
                waterfallListState.scrollToItem(target)
            } else {
                gridState.scrollToItem(target)
            }
        }
    }

    SharedTransitionLayout(modifier = modifier.fillMaxSize()) {
        val sharedTransitionScope = this

        AnimatedVisibility(
            visible = uiState.activeViewerIndex == null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val galleryVisibilityScope = this
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(onClick = onBack) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "返回",
                                    )
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        text = uiState.summary.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (mediaItems.isNotEmpty()) {
                                        val offlinePrefix = if (isOfflineVault) "離線封存 · " else ""
                                        Text(
                                            text = "$offlinePrefix${mediaItems.size} 張圖片",
                                            style = MaterialTheme.typography.labelSmall.merge(
                                                TextStyle(fontFeatureSettings = "tnum"),
                                            ),
                                            color = if (isOfflineVault) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            },
                            actions = {
                                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "閱讀設定") }
                                val currentDetail = uiState.detail
                                if (currentDetail == null && !isOfflineVault && onCachePending != null) {
                                    IconButton(enabled = !cachePending, onClick = onCachePending) {
                                        Icon(Icons.Default.Download, if (cachePending) "已排隊" else "整篇快取")
                                    }
                                }
                                if (!isOfflineVault &&
                                    currentDetail != null &&
                                    onArchivePost != null &&
                                    mediaItems.isNotEmpty()
                                ) {
                                    IconButton(
                                        enabled = !archiveActive && archiveProgress?.first != mediaItems.size,
                                        onClick = { onArchivePost(currentDetail) },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = "封存下載",
                                        )
                                    }
                                }
                                IconButton(onClick = { viewModel.toggleGalleryMode() }) {
                                    Icon(
                                        imageVector = if (uiState.galleryMode == GalleryMode.WATERFALL) {
                                            Icons.Default.GridView
                                        } else {
                                            Icons.Default.ViewAgenda
                                        },
                                        contentDescription = if (uiState.galleryMode == GalleryMode.WATERFALL) {
                                            "切換為網格"
                                        } else {
                                            "切換為瀑布流"
                                        },
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyUrlToClipboard(context, uiState.summary.url)
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "複製原始網址",
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        onOpenInWebView(
                                            uiState.summary.url,
                                            uiState.summary.siteId.displayName,
                                            "瀏覽原文章頁面",
                                        )
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.OpenInBrowser,
                                        contentDescription = "在內建瀏覽器開啟",
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                            ),
                        )
                        if (archiveProgress != null) {
                            val (done, total) = archiveProgress
                            Text(
                                "$archiveStatus · $done / $total",
                                modifier = Modifier.padding(horizontal = 16.dp),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            if (archiveActive) {
                                androidx.compose.material3.LinearProgressIndicator(progress = {
                                    done.toFloat() /
                                        total.coerceAtLeast(1)
                                }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        uiState.detail?.inspectionUrl?.let { url ->
                            androidx.compose.material3.TextButton(onClick = {
                                onOpenInWebView(url, uiState.summary.siteId.displayName, "部分頁面未取得圖片")
                            }) { Text("部分頁面未取得圖片 · 查看原頁") }
                        }
                        if (!isOfflineVault && uiState.detail?.gallerySettled == false) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "已取得 ${mediaItems.size} 張，圖片可能尚未載齊",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                androidx.compose.material3.TextButton(
                                    onClick = viewModel::loadDetail,
                                    enabled = !uiState.isLoading,
                                ) {
                                    Text(if (uiState.isLoading) "載入中" else "重新讀取")
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(innerPadding),
                ) {
                    when {
                        uiState.isLoading && uiState.detail == null -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        uiState.failure != null && uiState.detail == null -> {
                            val failure = uiState.failure!!
                            ReaderFailureView(
                                failure = failure,
                                sourceUrl = uiState.summary.url,
                                onRetry = { viewModel.loadDetail() },
                                onVerify = { url, reason ->
                                    onOpenInWebView(url, uiState.summary.siteId.displayName, reason)
                                },
                            )
                        }
                        mediaItems.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isOfflineVault) {
                                        "這篇文章尚無可離線閱讀的圖片"
                                    } else {
                                        uiState.detail?.bodyText?.takeIf { it.isNotBlank() } ?: "此文章未包含可解析的圖片"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        uiState.galleryMode == GalleryMode.WATERFALL -> {
                            WaterfallGallery(
                                allowAhead = prefetchAllowed || isOfflineVault,
                                mediaItems = mediaItems,
                                siteId = uiState.summary.siteId,
                                postId = uiState.summary.id,
                                sourceUrl = uiState.summary.url,
                                retryNonces = uiState.retryNonces,
                                vaultMediaLocator = vaultMediaLocator,
                                listState = waterfallListState,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = galleryVisibilityScope,
                                onItemClick = { viewModel.openViewer(it) },
                                onRetryItem = { viewModel.retryMediaItem(it) },
                            )
                        }
                        else -> {
                            GridGallery(
                                allowAhead = prefetchAllowed || isOfflineVault,
                                mediaItems = mediaItems,
                                siteId = uiState.summary.siteId,
                                postId = uiState.summary.id,
                                sourceUrl = uiState.summary.url,
                                retryNonces = uiState.retryNonces,
                                vaultMediaLocator = vaultMediaLocator,
                                gridState = gridState,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = galleryVisibilityScope,
                                onItemClick = { viewModel.openViewer(it) },
                                onRetryItem = { viewModel.retryMediaItem(it) },
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.activeViewerIndex != null && mediaItems.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val viewerVisibilityScope = this
            val initialPage = (uiState.activeViewerIndex ?: 0).coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0))
            FullscreenMediaViewer(
                allowAhead = prefetchAllowed || isOfflineVault,
                mediaItems = mediaItems,
                initialPage = initialPage,
                onSaveImage = onSaveImage,
                siteId = uiState.summary.siteId,
                postId = uiState.summary.id,
                sourceUrl = uiState.summary.url,
                retryNonces = uiState.retryNonces,
                vaultMediaLocator = vaultMediaLocator,
                isReverseHorizontal = isReverseHorizontal,
                onToggleReverseHorizontal = onToggleReverseHorizontal,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = viewerVisibilityScope,
                onPageChanged = { viewModel.onViewerPageChanged(it) },
                onRetryItem = { viewModel.retryMediaItem(it) },
                onCopyUrl = { copyUrlToClipboard(context, uiState.summary.url) },
                onOpenInWebView = {
                    onOpenInWebView(
                        uiState.summary.url,
                        uiState.summary.siteId.displayName,
                        "瀏覽原文章頁面",
                    )
                },
                onDismiss = { viewModel.dismissViewer() },
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun WaterfallGallery(
    allowAhead: Boolean,
    mediaItems: List<MediaItem>,
    siteId: SiteId,
    postId: String,
    sourceUrl: String,
    retryNonces: Map<String, Int>,
    vaultMediaLocator: VaultMediaLocator,
    listState: LazyListState,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onItemClick: (Int) -> Unit,
    onRetryItem: (String) -> Unit,
) {
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(
            items = mediaItems,
            key = { _, item -> item.id },
        ) { index, item ->
            val nonce = retryNonces[item.id] ?: 0
            val context = LocalContext.current
            val request = remember(item.url, nonce) {
                buildMediaRequest(context, item, siteId, postId, sourceUrl, nonce, vaultMediaLocator)
            }

            with(sharedTransitionScope) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "media-${item.id}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                        .clickable { onItemClick(index) },
                ) {
                    key(item.id, nonce) {
                        SubcomposeAsyncImage(
                            model = if (allowAhead ||
                                listState.layoutInfo.visibleItemsInfo.any { it.index == index }
                            ) {
                                request
                            } else {
                                null
                            },
                            contentDescription = "圖片 ${index + 1}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            loading = {
                                MediaPlaceholder(Modifier.fillMaxWidth().height(240.dp))
                            },
                            error = {
                                MediaErrorCard(
                                    item = item,
                                    onRetry = { onRetryItem(item.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun GridGallery(
    allowAhead: Boolean,
    mediaItems: List<MediaItem>,
    siteId: SiteId,
    postId: String,
    sourceUrl: String,
    retryNonces: Map<String, Int>,
    vaultMediaLocator: VaultMediaLocator,
    gridState: LazyGridState,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onItemClick: (Int) -> Unit,
    onRetryItem: (String) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = gridState,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(
            items = mediaItems,
            key = { _, item -> item.id },
        ) { index, item ->
            val nonce = retryNonces[item.id] ?: 0
            val context = LocalContext.current
            val request = remember(item.url, nonce) {
                buildMediaRequest(context, item, siteId, postId, sourceUrl, nonce, vaultMediaLocator)
            }

            with(sharedTransitionScope) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.75f)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "media-${item.id}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                        .clickable { onItemClick(index) },
                ) {
                    key(item.id, nonce) {
                        SubcomposeAsyncImage(
                            model = if (allowAhead ||
                                gridState.layoutInfo.visibleItemsInfo.any { it.index == index }
                            ) {
                                request
                            } else {
                                null
                            },
                            contentDescription = "圖片 ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            loading = {
                                MediaPlaceholder(Modifier.fillMaxSize())
                            },
                            error = {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable { onRetryItem(item.id) }
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BrokenImage,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "重試",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                        )
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall.merge(
                                TextStyle(fontFeatureSettings = "tnum"),
                            ),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun FullscreenMediaViewer(
    allowAhead: Boolean,
    mediaItems: List<MediaItem>,
    initialPage: Int,
    siteId: SiteId,
    postId: String,
    sourceUrl: String,
    retryNonces: Map<String, Int>,
    vaultMediaLocator: VaultMediaLocator,
    isReverseHorizontal: Boolean,
    onToggleReverseHorizontal: (() -> Unit)?,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onPageChanged: (Int) -> Unit,
    onRetryItem: (String) -> Unit,
    onSaveImage: ((MediaItem) -> Unit)?,
    onCopyUrl: () -> Unit,
    onOpenInWebView: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { mediaItems.size })
    val thumbnailListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var showChrome by remember { mutableStateOf(true) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(pagerState.currentPage) {
        onPageChanged(pagerState.currentPage)
        if (mediaItems.isNotEmpty()) {
            thumbnailListState.animateScrollToItem((pagerState.currentPage - 2).coerceAtLeast(0))
        }
    }

    BackHandler {
        onDismiss()
    }

    val backdropAlpha = (1f - (abs(dragOffsetY) / 600f)).coerceIn(0.2f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backdropAlpha)),
    ) {
        HorizontalPager(
            state = pagerState,
            reverseLayout = isReverseHorizontal,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = mediaItems[page]
            val nonce = retryNonces[item.id] ?: 0
            val context = LocalContext.current
            val request = remember(item.url, nonce) {
                buildMediaRequest(context, item, siteId, postId, sourceUrl, nonce, vaultMediaLocator)
            }
            val zoomableState = rememberZoomableState()
            val zoomableImageState = rememberZoomableImageState(zoomableState)
            val isUnzoomed = (zoomableState.zoomFraction ?: 0f) <= 0.02f

            val pageModifier = if (page == pagerState.currentPage) {
                with(sharedTransitionScope) {
                    Modifier
                        .fillMaxSize()
                        .offset { IntOffset(0, dragOffsetY.roundToInt()) }
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "media-${item.id}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                }
            } else {
                Modifier.fillMaxSize()
            }

            Box(
                modifier = pageModifier.then(
                    if (isUnzoomed && page == pagerState.currentPage) {
                        Modifier.pointerInput(page) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (abs(dragOffsetY) > 160f) {
                                        onDismiss()
                                    } else {
                                        dragOffsetY = 0f
                                    }
                                },
                                onDragCancel = { dragOffsetY = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    dragOffsetY += dragAmount
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
                contentAlignment = Alignment.Center,
            ) {
                key(item.id, nonce) {
                    ZoomableAsyncImage(
                        model = if (allowAhead ||
                            pagerState.layoutInfo.visiblePagesInfo.any { it.index == page }
                        ) {
                            request
                        } else {
                            null
                        },
                        contentDescription = "全螢幕圖片 ${page + 1}",
                        state = zoomableImageState,
                        contentScale = ContentScale.Fit,
                        onClick = { showChrome = !showChrome },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        val currentItem = mediaItems.getOrNull(pagerState.currentPage)

        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "關閉檢視器",
                        tint = Color.White,
                    )
                }
                Text(
                    text = "${pagerState.currentPage + 1} / ${mediaItems.size}",
                    style = MaterialTheme.typography.titleMedium.merge(
                        TextStyle(fontFeatureSettings = "tnum"),
                    ),
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                if (onToggleReverseHorizontal != null) {
                    FilterChip(
                        selected = isReverseHorizontal,
                        onClick = onToggleReverseHorizontal,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = "切換左右翻頁方向",
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = if (isReverseHorizontal) "右→左" else "左→右",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.White.copy(alpha = 0.12f),
                            labelColor = Color.White,
                            iconColor = Color.White,
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            selectedLabelColor = Color.White,
                            selectedLeadingIconColor = Color.White,
                        ),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                if (currentItem != null && onSaveImage != null) {
                    IconButton(onClick = { onSaveImage(currentItem) }) {
                        Icon(Icons.Default.Download, "另存這張圖片", tint = Color.White)
                    }
                }
                IconButton(onClick = onCopyUrl) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "複製原始網址",
                        tint = Color.White,
                    )
                }
                IconButton(onClick = onOpenInWebView) {
                    Icon(
                        imageVector = Icons.Default.OpenInBrowser,
                        contentDescription = "在內建瀏覽器開啟",
                        tint = Color.White,
                    )
                }
            }
        }

        if (currentItem != null) {
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.72f))
                        .navigationBarsPadding(),
                ) {
                    if (mediaItems.size > 1) {
                        LazyRow(
                            state = thumbnailListState,
                            reverseLayout = isReverseHorizontal,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp),
                        ) {
                            itemsIndexed(
                                items = mediaItems,
                                key = { _, item -> "thumb-${item.id}" },
                            ) { index, thumbItem ->
                                val isCurrent = index == pagerState.currentPage
                                val thumbNonce = retryNonces[thumbItem.id] ?: 0
                                val thumbContext = LocalContext.current
                                val thumbRequest = remember(thumbItem.url, thumbNonce) {
                                    buildMediaRequest(
                                        thumbContext,
                                        thumbItem,
                                        siteId,
                                        postId,
                                        sourceUrl,
                                        thumbNonce,
                                        vaultMediaLocator,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 48.dp, height = 60.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF1C1F26))
                                        .then(
                                            if (isCurrent) {
                                                Modifier.border(
                                                    width = 2.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = RoundedCornerShape(6.dp),
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(index)
                                            }
                                        },
                                ) {
                                    SubcomposeAsyncImage(
                                        model = if (allowAhead ||
                                            thumbnailListState.layoutInfo.visibleItemsInfo.any { it.index == index }
                                        ) {
                                            thumbRequest
                                        } else {
                                            null
                                        },
                                        contentDescription = "縮圖 ${index + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val host = remember(currentItem.url) {
                            Uri.parse(currentItem.url).host ?: currentItem.url
                        }
                        Text(
                            text = host,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9AA3B2),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        IconButton(onClick = { onRetryItem(currentItem.id) }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "重新載入圖片",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun copyUrlToClipboard(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Kura URL", url))
    Toast.makeText(context, "已複製原始網址", Toast.LENGTH_SHORT).show()
}

@Composable
private fun MediaErrorCard(item: MediaItem, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val host = remember(item.url) { Uri.parse(item.url).host ?: "unknown host" }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, HairlineDivider),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "圖片載入失敗",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = host,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(onClick = onRetry) {
                Text("重試")
            }
        }
    }
}

@Composable
private fun ReaderFailureView(
    sourceUrl: String,
    failure: FetchFailure,
    onRetry: () -> Unit,
    onVerify: (url: String, reason: String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            when (failure) {
                FetchFailure.WebViewUnavailable -> {
                    Text(FetchFailure.WebViewUnavailable.MESSAGE)
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRetry) { Text("重試") }
                }
                is FetchFailure.VerificationRequired -> {
                    Text(
                        text = failure.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = { onVerify(failure.verificationUrl, failure.reason) }) {
                        Text("用內建瀏覽器查看")
                    }
                }
                is FetchFailure.HttpError -> {
                    Text(
                        text = "HTTP ${failure.statusCode}: ${failure.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRetry) { Text("重試") }
                }
                is FetchFailure.NetworkError -> {
                    Text(
                        text = "網路錯誤：${failure.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRetry) { Text("重試") }
                }
                is FetchFailure.ParseError -> {
                    Text(
                        text = "解析錯誤：${failure.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRetry) { Text("重試") }
                }
            }
            if (failure !is FetchFailure.VerificationRequired && failure != FetchFailure.WebViewUnavailable) {
                OutlinedButton(onClick = { onVerify(sourceUrl, "請查看網站訊息，完成後可返回重試。") }) {
                    Text("用內建瀏覽器查看")
                }
            }
        }
    }
}

private fun buildMediaRequest(
    context: android.content.Context,
    item: MediaItem,
    siteId: SiteId,
    postId: String,
    sourceUrl: String,
    retryNonce: Int,
    vaultMediaLocator: VaultMediaLocator,
): ImageRequest {
    val localFile = vaultMediaLocator.findLocalMediaFile(siteId, postId, item.id)
    if (localFile != null) {
        return ImageRequest.Builder(context)
            .data(localFile)
            .memoryCacheKey(item.url)
            .placeholderMemoryCacheKey(item.url)
            .build()
    }

    val origin = runCatching {
        val parsed = Uri.parse(sourceUrl)
        if (parsed.scheme != null && parsed.host != null) {
            "${parsed.scheme}://${parsed.host}/"
        } else {
            null
        }
    }.getOrNull()

    val dataModel: Any = if (item.fetchViaBrowser) {
        BrowserImageRequest(url = item.url, refererUrl = sourceUrl)
    } else {
        item.url
    }

    return ImageRequest.Builder(context)
        .data(dataModel)
        .memoryCacheKey(item.url)
        .placeholderMemoryCacheKey(item.url)
        .diskCacheKey(item.url)
        .apply {
            if (retryNonce > 0) {
                diskCachePolicy(CachePolicy.WRITE_ONLY)
                memoryCachePolicy(CachePolicy.WRITE_ONLY)
            }
        }
        .httpHeaders(
            NetworkHeaders.Builder()
                .set(RefererPolicyInterceptor.HEADER_REFERER_POLICY, item.refererPolicy.name)
                .apply {
                    if (origin != null) {
                        set(RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN, origin)
                    }
                }
                .build(),
        )
        .build()
}
