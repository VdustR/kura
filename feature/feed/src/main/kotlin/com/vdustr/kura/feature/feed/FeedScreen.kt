package com.vdustr.kura.feature.feed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.ui.PostCoverCard
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val HairlineDivider = Color(0xFF252932)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    onPostClick: (PostSummary) -> Unit,
    onRequestVerification: (url: String, siteName: String, reason: String) -> Unit,
    modifier: Modifier = Modifier,
    prefetchAllowed: Boolean = true,
    archiveAction: @Composable (PostSummary) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArticleLink: (String) -> Boolean,
    onOpenVault: (() -> Unit)? = null,
    orderedSites: List<SiteId> = SiteId.entries,
    hiddenSites: Set<SiteId> = emptySet(),
    gridState: LazyGridState = rememberLazyGridState(),
    siteScrollState: ScrollState = rememberScrollState(),
) {
    val uiState by viewModel.uiState.collectAsState()
    var linkInput by remember { mutableStateOf<String?>(null) }
    var invalidLink by remember { mutableStateOf(false) }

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

    val manualPagination = uiState.selectedSite == SiteId.DCARD_SEX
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
        if (!manualPagination &&
            (shouldLoadMore || uiState.posts.isEmpty()) &&
            uiState.nextCursor != null &&
            uiState.failure == null
        ) {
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
            val boards = viewModel.boards
            if (boards.size > 1) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    boards.forEach { board ->
                        FilterChip(
                            selected = board == viewModel.selectedBoard,
                            onClick = { viewModel.selectBoard(board.boardKey) },
                            label = { Text(board.title.removePrefix("JKF ")) },
                        )
                    }
                }
            }
            if (uiState.selectedSite == SiteId.V2PH || uiState.selectedSite.v2phDirectory != null) {
                TextButton(onClick = {
                    onRequestVerification(
                        "https://www.v2ph.com" + (uiState.selectedSite.v2phDirectory ?: "/"),
                        "V2PH",
                        "請查看網站訊息，完成後返回。",
                    )
                }) { Text(if (uiState.failure == null) "登入 V2PH" else "用內建瀏覽器查看") }
            }
            HorizontalDivider(color = HairlineDivider, thickness = 1.dp)

            val failure = uiState.failure
            if (manualPagination &&
                failure != null &&
                failure !is FetchFailure.VerificationRequired &&
                failure != FetchFailure.WebViewUnavailable
            ) {
                TextButton(onClick = {
                    onRequestVerification("https://www.dcard.tw/f/sex", "Dcard 西斯", "可在網站查看看板狀態。")
                }) {
                    Text("用內建瀏覽器查看")
                }
            }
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

            val visibleSites = orderedSites.filter { it !in hiddenSites && it in uiState.supportedSites }
            Box(
                Modifier.fillMaxSize().pointerInput(visibleSites, uiState.selectedSite) {
                    var distance = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { distance = 0f },
                        onDragEnd = {
                            val index = visibleSites.indexOf(uiState.selectedSite)
                            if (kotlin.math.abs(distance) >= 64.dp.toPx()) {
                                visibleSites.getOrNull(index + if (distance < 0) 1 else -1)?.let(viewModel::selectSite)
                            }
                        },
                    ) { _, delta -> distance += delta }
                },
            ) {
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
                                    titleAction = { archiveAction(post) },
                                )
                            }

                            if (manualPagination &&
                                uiState.nextCursor != null &&
                                !uiState.isLoadingMore &&
                                failure == null
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    TextButton(onClick = viewModel::loadMore) { Text("載入下一頁") }
                                }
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
fun SiteOrderDialog(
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
fun PttPushFilterBar(minPushCount: Int, onChange: (Int) -> Unit) {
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
