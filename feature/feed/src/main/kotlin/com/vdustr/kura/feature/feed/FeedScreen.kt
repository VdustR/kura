package com.vdustr.kura.feature.feed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.ImageNotSupported
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.size.Precision
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.RefererPolicy
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.RefererPolicyInterceptor
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val HairlineDivider = Color(0xFF252932)
private val SkeletonSurface = Color(0xFF1C1F26)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    onPostClick: (PostSummary) -> Unit,
    onRequestVerification: (url: String, siteName: String, reason: String) -> Unit,
    modifier: Modifier = Modifier,
    prefetchAllowed: Boolean = true,
    onOpenSettings: () -> Unit,
    onOpenArticleLink: (String) -> Boolean,
    onOpenVault: (() -> Unit)? = null,
    orderedSites: List<SiteId> = SiteId.entries,
    hiddenSites: Set<SiteId> = emptySet(),
    onHiddenSitesChange: (Set<SiteId>) -> Unit = {},
    onSiteOrderChange: ((List<SiteId>) -> Unit)? = null,
    pttMinPushCount: Int = 50,
    onPttMinPushCountChange: ((Int) -> Unit)? = null,
    gridState: LazyGridState = rememberLazyGridState(),
    siteScrollState: ScrollState = rememberScrollState(),
) {
    val uiState by viewModel.uiState.collectAsState()
    var linkInput by remember { mutableStateOf<String?>(null) }
    var invalidLink by remember { mutableStateOf(false) }
    var showOrderDialog by remember { mutableStateOf(false) }

    val visiblePostIds by remember(gridState) {
        derivedStateOf {
            gridState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> info.key as? String }
                .filter { it != "loading_more" }
        }
    }

    LaunchedEffect(visiblePostIds, uiState.posts.size, prefetchAllowed) {
        viewModel.onVisiblePostsChanged(visiblePostIds, prefetchAllowed)
    }
    DisposableEffect(viewModel) {
        onDispose { viewModel.onVisiblePostsChanged(emptyList()) }
    }

    val shouldLoadMore by remember(gridState, prefetchAllowed) {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - (if (prefetchAllowed) 6 else 1)
        }
    }

    LaunchedEffect(
        shouldLoadMore,
        uiState.nextCursor,
        uiState.selectedSite,
        uiState.isRefreshing,
        uiState.isLoadingInitial,
    ) {
        if ((shouldLoadMore || uiState.posts.isEmpty()) && uiState.nextCursor != null && uiState.failure == null) {
            viewModel.loadMore()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Kura",
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.selectedSite.displayName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        invalidLink = false
                        linkInput = ""
                    }) {
                        Icon(Icons.Default.Link, "開啟文章網址")
                    }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "閱讀設定") }
                    if (onSiteOrderChange != null) {
                        IconButton(onClick = { showOrderDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.SwapVert,
                                contentDescription = "自訂網站排序",
                            )
                        }
                    }
                    if (onOpenVault != null) {
                        IconButton(onClick = onOpenVault) {
                            Icon(
                                imageVector = Icons.Default.FolderSpecial,
                                contentDescription = "離線 Vault",
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "重新整理",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
        ) {
            SiteFilterRow(
                scrollState = siteScrollState,
                selectedSite = uiState.selectedSite,
                orderedSites = orderedSites.filterNot(hiddenSites::contains),
                supportedSites = uiState.supportedSites,
                onSelectSite = { site -> viewModel.selectSite(site) },
            )
            if (uiState.selectedSite == SiteId.V2PH || uiState.selectedSite.v2phDirectory != null) {
                TextButton(onClick = {
                    onRequestVerification("https://www.v2ph.com/", "V2PH", "請從網站選單登入，完成後返回相簿。")
                }) { Text("登入 V2PH") }
            }
            if (uiState.selectedSite == SiteId.PTT_BEAUTY && onPttMinPushCountChange != null) {
                PttPushFilterBar(
                    minPushCount = pttMinPushCount,
                    onChange = { next ->
                        onPttMinPushCountChange(next)
                        viewModel.refresh()
                    },
                )
            }
            HorizontalDivider(color = HairlineDivider, thickness = 1.dp)

            val failure = uiState.failure
            if (failure is FetchFailure.VerificationRequired) {
                VerificationBanner(
                    failure = failure,
                    onVerifyClick = {
                        onRequestVerification(
                            failure.verificationUrl,
                            failure.siteId.displayName,
                            failure.reason,
                        )
                    },
                )
            } else if (failure != null && uiState.posts.isNotEmpty()) {
                InlineErrorBanner(
                    failure = failure,
                    onRetry = { if (uiState.appendFailed) viewModel.loadMore() else viewModel.refresh() },
                )
            }

            when {
                uiState.isLoadingInitial && uiState.posts.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                failure != null && failure !is FetchFailure.VerificationRequired && uiState.posts.isEmpty() -> {
                    EmptyErrorState(
                        failure = failure,
                        onRetry = { if (uiState.appendFailed) viewModel.loadMore() else viewModel.loadInitial() },
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = gridState,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = uiState.posts,
                            key = { _, post -> post.id },
                            contentType = { _, _ -> "post_card" },
                        ) { _, post ->
                            PostCoverCard(
                                post = post,
                                loadCover = prefetchAllowed || post.id in visiblePostIds,
                                isEnriching = post.id in uiState.enrichingIds,
                                onClick = { onPostClick(post) },
                            )
                        }

                        if (uiState.isLoadingMore) {
                            item(
                                key = "loading_more",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    linkInput?.let { input ->
        AlertDialog(
            onDismissRequest = { linkInput = null },
            title = { Text("開啟文章網址") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        linkInput = it
                        invalidLink = false
                    },
                    label = { Text("文章網址") },
                    singleLine = true,
                    isError = invalidLink,
                    supportingText = { if (invalidLink) Text("請輸入支援網站的文章或相簿網址") },
                )
            },
            confirmButton = {
                TextButton(enabled = input.isNotBlank(), onClick = {
                    if (onOpenArticleLink(input)) linkInput = null else invalidLink = true
                }) { Text("開啟") }
            },
            dismissButton = { TextButton(onClick = { linkInput = null }) { Text("取消") } },
        )
    }

    if (showOrderDialog && onSiteOrderChange != null) {
        SiteOrderDialog(
            orderedSites = orderedSites,
            hiddenSites = hiddenSites,
            onHiddenSitesChange = onHiddenSitesChange,
            onMove = { from, to ->
                onSiteOrderChange(moveSite(orderedSites, from, to))
            },
            onReset = {
                onHiddenSitesChange(SiteId.entries.filter { it.v2phDirectory != null }.toSet())
                onSiteOrderChange(SiteId.entries.filter { it in uiState.supportedSites })
            },
            onDismiss = { showOrderDialog = false },
        )
    }
}

@Composable
private fun SiteFilterRow(
    scrollState: ScrollState,
    selectedSite: SiteId,
    orderedSites: List<SiteId>,
    supportedSites: Set<SiteId>,
    onSelectSite: (SiteId) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        orderedSites.forEach { site ->
            val supported = site in supportedSites
            val label = if (supported) site.displayName else "${site.displayName} (即將支援)"
            FilterChip(
                selected = site == selectedSite,
                enabled = supported,
                onClick = { onSelectSite(site) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                ),
            )
        }
    }
}

@Composable
private fun SiteOrderDialog(
    orderedSites: List<SiteId>,
    hiddenSites: Set<SiteId>,
    onHiddenSitesChange: (Set<SiteId>) -> Unit,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to -> onMove(from.index, to.index) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自訂網站排序") },
        text = {
            LazyColumn(state = listState) {
                itemsIndexed(orderedSites, key = { _, site -> site.name }) { index, site ->
                    ReorderableItem(reorder, key = site.name) { dragging ->
                        val hidden = site in hiddenSites
                        Row(
                            Modifier.fillMaxWidth().background(
                                if (dragging) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(48.dp).draggableHandle().semantics {
                                    customActions = buildList {
                                        if (index >
                                            0
                                        ) {
                                            add(
                                                CustomAccessibilityAction("上移") {
                                                    onMove(index, index - 1)
                                                    true
                                                },
                                            )
                                        }
                                        if (index <
                                            orderedSites.lastIndex
                                        ) {
                                            add(
                                                CustomAccessibilityAction("下移") {
                                                    onMove(
                                                        index,
                                                        index + 1,
                                                    )
                                                    true
                                                },
                                            )
                                        }
                                    }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Default.DragHandle, "拖曳 ${site.displayName}") }
                            Text(site.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(
                                enabled = hidden || orderedSites.count { it !in hiddenSites } > 1,
                                onClick = {
                                    onHiddenSitesChange(if (hidden) hiddenSites - site else hiddenSites + site)
                                },
                            ) {
                                Icon(
                                    if (hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    if (hidden) "顯示 ${site.displayName}" else "隱藏 ${site.displayName}",
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onReset) {
                Text("重設預設")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
    )
}

@Composable
private fun PttPushFilterBar(minPushCount: Int, onChange: (Int) -> Unit) {
    val presets = listOf(0 to "全部", 10 to "10+", 30 to "30+", 50 to "50+", 100 to "爆")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (minPushCount == 0) "推文: 全部" else "推文 ≥ $minPushCount",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 4.dp),
        )
        presets.forEach { (value, label) ->
            FilterChip(
                selected = minPushCount == value,
                onClick = { if (minPushCount != value) onChange(value) },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                ),
            )
        }
        OutlinedButton(
            onClick = { onChange((minPushCount - 5).coerceAtLeast(0)) },
            enabled = minPushCount > 0,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("-5", style = MaterialTheme.typography.labelSmall)
        }
        OutlinedButton(
            onClick = { onChange((minPushCount + 5).coerceAtMost(100)) },
            enabled = minPushCount < 100,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("+5", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PostCoverCard(post: PostSummary, loadCover: Boolean, isEnriching: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val coverUrl = post.coverUrl
    val countHint = post.imageCountHint

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, HairlineDivider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                    .background(SkeletonSurface),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loadCover && coverUrl != null -> {
                        val request = remember(coverUrl, post.coverFetchViaBrowser, post.url) {
                            val dataModel: Any = if (post.coverFetchViaBrowser) {
                                BrowserImageRequest(url = coverUrl, refererUrl = post.url)
                            } else {
                                coverUrl
                            }
                            ImageRequest.Builder(context)
                                .data(dataModel)
                                .size(540, 720)
                                .precision(Precision.INEXACT)
                                .memoryCacheKey(coverUrl)
                                .diskCacheKey(coverUrl)
                                .httpHeaders(
                                    NetworkHeaders.Builder()
                                        .set(
                                            RefererPolicyInterceptor.HEADER_REFERER_POLICY,
                                            RefererPolicy.NONE.name,
                                        )
                                        .build(),
                                )
                                .build()
                        }
                        SubcomposeAsyncImage(
                            model = request,
                            contentDescription = post.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            loading = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(SkeletonSurface),
                                )
                            },
                            error = {
                                Icon(
                                    imageVector = Icons.Default.BrokenImage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    countHint == 0 -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.ImageNotSupported,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "無圖片",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    isEnriching -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                }
            }

            val accentColor = MaterialTheme.colorScheme.primary
            val textColor = MaterialTheme.colorScheme.onSurface
            val titleWithCount = remember(post.title, countHint, accentColor, textColor) {
                buildAnnotatedString {
                    if (countHint != null) {
                        withStyle(
                            SpanStyle(
                                color = accentColor,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        ) {
                            append("[${countHint}P]")
                        }
                        append(" ")
                    }
                    withStyle(SpanStyle(color = textColor, fontWeight = FontWeight.Medium)) {
                        append(post.title)
                    }
                }
            }

            Text(
                text = titleWithCount,
                style = MaterialTheme.typography.bodyMedium,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun VerificationBanner(failure: FetchFailure.VerificationRequired, onVerifyClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "需要網站驗證",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = failure.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onVerifyClick) {
                Text("使用內建瀏覽器驗證")
            }
        }
    }
}

@Composable
private fun InlineErrorBanner(failure: FetchFailure, onRetry: () -> Unit) {
    val msg = when (failure) {
        FetchFailure.WebViewUnavailable -> FetchFailure.WebViewUnavailable.MESSAGE
        is FetchFailure.HttpError -> "HTTP ${failure.statusCode}: ${failure.message}"
        is FetchFailure.NetworkError -> "網路連線失敗：${failure.message}"
        is FetchFailure.ParseError -> "解析失敗：${failure.message}"
        is FetchFailure.VerificationRequired -> failure.reason
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onRetry) {
            Text("重試")
        }
    }
}

@Composable
private fun EmptyErrorState(failure: FetchFailure, onRetry: () -> Unit) {
    val msg = when (failure) {
        FetchFailure.WebViewUnavailable -> FetchFailure.WebViewUnavailable.MESSAGE
        is FetchFailure.HttpError -> "HTTP ${failure.statusCode}: ${failure.message}"
        is FetchFailure.NetworkError -> "網路連線失敗：${failure.message}"
        is FetchFailure.ParseError -> "解析失敗：${failure.message}"
        is FetchFailure.VerificationRequired -> failure.reason
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRetry) {
                Text("重新載入")
            }
        }
    }
}
