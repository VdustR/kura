package com.vdustr.kura

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vdustr.kura.core.database.ExcludedImageEntity
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.WebViewVerificationContract
import com.vdustr.kura.core.network.WebViewVerificationRequest
import com.vdustr.kura.feature.feed.FeedScreen
import com.vdustr.kura.feature.feed.FeedViewModel
import com.vdustr.kura.feature.reader.ReaderScreen
import com.vdustr.kura.feature.reader.ReaderViewModel
import com.vdustr.kura.feature.vault.ArchiveFileMenuItems
import com.vdustr.kura.feature.vault.VaultScreen
import com.vdustr.kura.feature.vault.VaultViewModel
import com.vdustr.kura.feature.vault.rememberArchiveFileActions
import kotlinx.coroutines.launch

private val KuraDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7AA2F7),
    background = Color(0xFF0B0C0E),
    surface = Color(0xFF14161A),
    surfaceVariant = Color(0xFF1C1F26),
    onBackground = Color(0xFFF2F4F8),
    onSurface = Color(0xFFF2F4F8),
    onSurfaceVariant = Color(0xFF9AA3B2),
)

private sealed interface AppScreen {
    data object Feed : AppScreen
    data object Vault : AppScreen
    data class Reader(
        val summary: PostSummary,
        val offlineDetail: PostDetail? = null,
        val returnToVault: Boolean = false,
    ) : AppScreen
}

class MainActivity : ComponentActivity() {
    private var pendingShare by mutableStateOf<Intent?>(null)

    private fun receiveShare(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") pendingShare = intent
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveShare(intent)
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { (application as KuraApplication).postDownloadManager.resumePending() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receiveShare(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val app = application as KuraApplication
        val siteSources = app.siteSources

        setContent {
            MaterialTheme(colorScheme = KuraDarkColorScheme) {
                var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Feed) }
                val scope = rememberCoroutineScope()
                var vaultVisit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
                val vaultState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                val notificationPermission =
                    rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                    ) {
                    }
                var requestedNotifications by androidx.compose.runtime.saveable.rememberSaveable {
                    mutableStateOf(false)
                }
                var hiddenSites by remember { mutableStateOf(app.hiddenSites) }
                var orderedSites by remember { mutableStateOf(app.customSiteOrder) }

                val feedViewModel: FeedViewModel = viewModel(
                    factory = FeedViewModel.factory(
                        sources = siteSources,
                        initialSite = orderedSites.firstOrNull { it !in hiddenSites } ?: SiteId.PTT_BEAUTY,
                    ),
                )

                var activeReaderVm by remember { mutableStateOf<ReaderViewModel?>(null) }
                val feedUiState by feedViewModel.uiState.collectAsState()
                val siteScrollState = rememberScrollState()
                val feedGridStates = remember { mutableMapOf<Pair<SiteId, String?>, LazyGridState>() }
                var pttMinPushCount by remember { mutableIntStateOf(app.pttMinPushCount) }
                var viewerReverseHorizontal by remember { mutableStateOf(app.viewerReverseHorizontal) }

                var settingsOpen by remember { mutableStateOf(false) }
                var cacheMiB by remember { mutableIntStateOf(app.cacheLimitMiB) }
                var prefetchMode by remember { mutableStateOf(app.prefetchMode) }
                val prefetchAllowed = androidx.compose.runtime.key(prefetchMode) {
                    remember(prefetchMode) {
                        app.networkPolicy.eligibility(prefetchMode)
                    }.collectAsState(initial = false).value
                }
                var orderOpen by remember { mutableStateOf(false) }
                var backupOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                if (backupOpen) BackupDialog(app) { backupOpen = false }
                if (orderOpen) {
                    com.vdustr.kura.feature.feed.SiteOrderDialog(
                        orderedSites = orderedSites,
                        hiddenSites = hiddenSites,
                        onHiddenSitesChange = { next ->
                            app.hiddenSites = next
                            hiddenSites = next
                            if (feedUiState.selectedSite in
                                next
                            ) {
                                feedViewModel.selectSite(orderedSites.first { it !in next })
                            }
                        },
                        onMove = { from, to ->
                            orderedSites = com.vdustr.kura.feature.feed.moveSite(orderedSites, from, to)
                            app.customSiteOrder = orderedSites
                        },
                        onReset = {
                            orderedSites = SiteId.entries.filter { it in siteSources }
                            app.customSiteOrder = orderedSites
                            hiddenSites = orderedSites.filter { it.hiddenByDefault }.toSet()
                            app.hiddenSites = hiddenSites
                            if (feedUiState.selectedSite in
                                hiddenSites
                            ) {
                                feedViewModel.selectSite(orderedSites.first { it !in hiddenSites })
                            }
                        },
                        onDismiss = { orderOpen = false },
                    )
                }
                if (settingsOpen && !backupOpen && !orderOpen) {
                    ReadingSettings(
                        cacheMiB, prefetchMode, { limit ->
                            app.setCacheLimit(limit)
                            cacheMiB = limit
                        }, { mode ->
                            app.setPrefetchMode(mode)
                            prefetchMode = mode
                        }, onOrder = { orderOpen = true }, onBackup = { backupOpen = true },
                        reverse = viewerReverseHorizontal, onReverse = { reverse ->
                            viewerReverseHorizontal = reverse
                            app.viewerReverseHorizontal = reverse
                        },
                        pttMin = pttMinPushCount, onPttMin = { value ->
                            pttMinPushCount = value
                            app.pttMinPushCount = value
                            if (feedUiState.selectedSite == SiteId.PTT_BEAUTY) feedViewModel.refresh()
                        }, onDismiss = { settingsOpen = false },
                    )
                }

                val verificationLauncher = rememberLauncherForActivityResult(
                    contract = WebViewVerificationContract(),
                ) { completed ->
                    if (completed) {
                        when (currentScreen) {
                            is AppScreen.Reader -> activeReaderVm?.loadDetail()
                            is AppScreen.Feed -> if (feedViewModel.uiState.value.appendFailed) {
                                feedViewModel.loadMore()
                            } else {
                                feedViewModel.refresh()
                            }
                            is AppScreen.Vault -> Unit
                        }
                    }
                }

                var pendingLook by remember { mutableStateOf<LinkDestination.JkfLookup?>(null) }
                if (pendingLook != null) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pendingLook = null },
                        text = { androidx.compose.material3.Text("正在開啟 JKF 文章…") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { pendingLook = null }) {
                                androidx.compose.material3.Text("取消")
                            }
                        },
                    )
                }
                androidx.compose.runtime.LaunchedEffect(pendingLook) {
                    val lookup = pendingLook ?: return@LaunchedEffect
                    val post = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                        com.vdustr.kura.source.jkf.resolveJkfLook(app.okHttpClient, lookup.id)
                    }
                    if (post != null) {
                        currentScreen = AppScreen.Reader(post)
                    } else {
                        verificationLauncher.launch(
                            WebViewVerificationRequest(lookup.url, "JKF", "", browseOnly = true),
                        )
                    }
                    pendingLook = null
                }
                fun openLink(text: String): Boolean {
                    when (
                        val link = resolveSharedLink(
                            text,
                            feedUiState.posts,
                            feedViewModel.selectedBoard?.siteId ?: feedUiState.selectedSite,
                        )
                    ) {
                        is LinkDestination.Reader -> {
                            pendingLook = null
                            currentScreen = AppScreen.Reader(link.post)
                        }
                        is LinkDestination.JkfLookup -> pendingLook = link
                        null -> return false
                    }
                    return true
                }
                androidx.compose.runtime.LaunchedEffect(pendingShare) {
                    val share = pendingShare ?: return@LaunchedEffect
                    pendingShare = null
                    val text = share.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                    if (openLink(text)) {
                        settingsOpen = false
                        orderOpen = false
                    } else {
                        android.widget.Toast.makeText(
                            this@MainActivity,
                            "找不到支援的文章網址",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                }

                val archives by remember {
                    app.database.downloadDao().observeAllTasks()
                }.collectAsState(initial = emptyList())
                val tasks = remember(archives) { archives.associateBy { it.postKey } }
                val vaultViewModel: VaultViewModel = viewModel(
                    factory = VaultViewModel.factory(
                        downloadDao = app.database.downloadDao(),
                        downloadManager = app.postDownloadManager,
                        vaultStorage = app.vaultStorage,
                    ),
                )
                val fileActions = rememberArchiveFileActions(
                    vaultViewModel,
                    archives,
                ) { deleted ->
                    val reader = currentScreen as? AppScreen.Reader
                    if (reader?.returnToVault == true &&
                        "${reader.summary.siteId.name}:${reader.summary.id}" == deleted
                    ) {
                        activeReaderVm = null
                        currentScreen = AppScreen.Vault
                    }
                }
                val archiveAction: @Composable (PostSummary, PostDetail?) -> Unit = { post, detail ->
                    val key = "${post.siteId.name}:${post.id}"
                    ArchiveButton(tasks[key], onPause = { scope.launch { app.postDownloadManager.pause(key) } }) {
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            !requestedNotifications &&
                            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            requestedNotifications = true
                            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        scope.launch { app.postDownloadManager.requestArchive(post, detail) }
                    }
                }
                when (val screen = currentScreen) {
                    is AppScreen.Feed -> {
                        FeedScreen(
                            archiveAction = { post -> archiveAction(post, null) },
                            viewModel = feedViewModel,
                            onOpenArticleLink = ::openLink,
                            onOpenSettings = { settingsOpen = true },
                            prefetchAllowed = prefetchAllowed && feedUiState.selectedSite != SiteId.DCARD_SEX,
                            orderedSites = orderedSites,
                            hiddenSites = hiddenSites,
                            siteScrollState = siteScrollState,
                            gridState = feedGridStates.getOrPut(
                                feedUiState.selectedSite to feedViewModel.selectedBoard?.boardKey,
                            ) {
                                LazyGridState()
                            },
                            onPostClick = { post ->
                                currentScreen = AppScreen.Reader(summary = post)
                            },
                            onOpenVault = {
                                vaultVisit++
                                currentScreen = AppScreen.Vault
                            },
                            onRequestVerification = { url, siteName, reason ->
                                verificationLauncher.launch(
                                    WebViewVerificationRequest(
                                        url = url,
                                        siteName = siteName,
                                        reason = reason,
                                    ),
                                )
                            },
                        )
                    }

                    is AppScreen.Vault -> {
                        BackHandler {
                            currentScreen = AppScreen.Feed
                        }
                        vaultState.SaveableStateProvider("vault") {
                            VaultScreen(
                                viewModel = vaultViewModel,
                                fileActions = fileActions,
                                visit = vaultVisit,
                                lastCompleted = app.prefs.getBoolean("vault_completed_tab", false),
                                saveCompleted = { app.prefs.edit().putBoolean("vault_completed_tab", it).apply() },
                                onOpenOriginal = { url, site, reason ->
                                    verificationLauncher.launch(WebViewVerificationRequest(url, site, reason))
                                },
                                onBack = { currentScreen = AppScreen.Feed },
                                onOpenOfflinePost = { offlineDetail ->
                                    currentScreen = AppScreen.Reader(
                                        summary = offlineDetail.summary,
                                        offlineDetail = offlineDetail,
                                        returnToVault = true,
                                    )
                                },
                            )
                        }
                    }

                    is AppScreen.Reader -> {
                        val backAction = {
                            activeReaderVm = null
                            currentScreen = if (screen.returnToVault) AppScreen.Vault else AppScreen.Feed
                        }
                        BackHandler(onBack = backAction)

                        val readerOwner = remember(screen) {
                            object : ViewModelStoreOwner {
                                override val viewModelStore = ViewModelStore()
                            }
                        }
                        DisposableEffect(readerOwner) {
                            onDispose { readerOwner.viewModelStore.clear() }
                        }
                        val readerSource = siteSources.getValue(screen.summary.siteId)
                        val readerViewModel: ReaderViewModel = viewModel(
                            viewModelStoreOwner = readerOwner,
                            factory = ReaderViewModel.factory(
                                siteSource = readerSource,
                                summary = screen.summary,
                                initialDetail = screen.offlineDetail,
                            ),
                        )
                        activeReaderVm = readerViewModel

                        val download = tasks["${screen.summary.siteId.name}:${screen.summary.id}"]
                        val readerState by readerViewModel.uiState.collectAsState()
                        val resolvedDetail = readerState.detail
                        val resolving = download != null && download.status in setOf("QUEUED", "DOWNLOADING")
                        androidx.compose.runtime.LaunchedEffect(resolvedDetail, resolving) {
                            if (resolvedDetail != null &&
                                resolvedDetail.mediaItems.isNotEmpty() &&
                                resolving &&
                                download?.totalCount == 0
                            ) {
                                app.useReaderDetailForArchive(resolvedDetail)
                            }
                        }
                        val saveImage = rememberSaveOriginal(app, screen.summary)
                        val postKey = "${screen.summary.siteId.name}:${screen.summary.id}"
                        val excluded by remember(postKey) { app.database.downloadDao().observeExcludedImages(postKey) }
                            .collectAsState(initial = null)
                        val exporting by vaultViewModel.exports.collectAsState()
                        ReaderScreen(
                            archiveAction = { detail -> archiveAction(screen.summary, detail) },
                            onSaveImage = saveImage,
                            excludedUrls = excluded,
                            onExclude = { url ->
                                scope.launch {
                                    app.database.downloadDao().excludeImages(
                                        listOf(ExcludedImageEntity(postKey, url)),
                                    )
                                }
                            },
                            onRestore = { url ->
                                scope.launch { app.database.downloadDao().restoreImage(postKey, url) }
                            },
                            archiveMenu = { close ->
                                if (download != null) {
                                    androidx.compose.material3.HorizontalDivider()
                                    ArchiveFileMenuItems(download, fileActions, postKey !in exporting, close)
                                }
                            },
                            archiveProgress = download?.let { it.completedCount to it.totalCount },
                            archiveActive = download?.status in setOf("QUEUED", "DOWNLOADING"),
                            archiveStatus = when (download?.status) {
                                "QUEUED" -> "排隊中"
                                "DOWNLOADING" -> if (download.totalCount == 0) "正在取得圖片清單" else "下載中"
                                "PAUSED" -> "已暫停"
                                "COMPLETED" -> "已下載"
                                "PARTIAL_FAILED", "FAILED" -> "下載失敗"
                                else -> ""
                            },
                            viewModel = readerViewModel,
                            onOpenSettings = { settingsOpen = true },
                            prefetchAllowed = prefetchAllowed && screen.summary.siteId != SiteId.DCARD_SEX,
                            smartPrefetcher = app.smartPrefetcher,
                            vaultMediaLocator = app.vaultStorage,
                            isOfflineVault = screen.offlineDetail != null,
                            isReverseHorizontal = viewerReverseHorizontal,
                            onToggleReverseHorizontal = {
                                val next = !viewerReverseHorizontal
                                viewerReverseHorizontal = next
                                app.viewerReverseHorizontal = next
                            },
                            onBack = backAction,
                            onOpenInWebView = { url, siteName, reason ->
                                verificationLauncher.launch(
                                    WebViewVerificationRequest(
                                        url = url,
                                        siteName = siteName,
                                        reason = reason,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
