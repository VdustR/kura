package com.vdustr.kura.feature.vault

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.download.VaultExporter
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.ui.PostCoverCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    viewModel: VaultViewModel,
    visit: Int,
    lastCompleted: Boolean,
    saveCompleted: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenOriginal: (String, String, String) -> Unit,
    onOpenOfflinePost: (PostDetail) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tasks = viewModel.tasks.collectAsState(initial = null).value ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun openArchive(task: DownloadTaskEntity) {
        scope.launch { viewModel.loadOfflineDetail(task)?.let(onOpenOfflinePost) }
    }

    val exports by viewModel.exports.collectAsState()
    var pendingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var completed by key(visit) {
        rememberSaveable { mutableStateOf(initialCompletedTab(tasks, lastCompleted)) }
    }
    LaunchedEffect(completed) { saveCompleted(completed) }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val notify: (String) -> Unit = { Toast.makeText(context.applicationContext, it, Toast.LENGTH_SHORT).show() }
    val zip =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"),
        ) { uri ->
            val key = pendingKey
            pendingKey = null
            tasks.find { it.postKey == key }?.let { task ->
                if (uri != null) {
                    viewModel.export(task, notify) { files, progress ->
                        VaultExporter.exportToZip(context.contentResolver, uri, files, progress)
                        "已匯出封存檔"
                    }
                }
            }
        }
    val directory = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val key = pendingKey
        pendingKey = null
        tasks.find { it.postKey == key }?.let { task ->
            if (tree != null) {
                viewModel.export(task, notify) { files, progress ->
                    val count = VaultExporter.exportToDirectory(context.contentResolver, tree, files, progress)
                    "已匯出 $count 個檔案至所選資料夾"
                }
            }
        }
    }
    var failureKey by rememberSaveable { mutableStateOf<String?>(null) }
    tasks.firstOrNull { it.postKey == failureKey && it.status.endsWith("FAILED") }?.let { task ->
        val reason by produceState<String?>(null, task) { value = viewModel.failureReason(task) }
        AlertDialog(
            onDismissRequest = { failureKey = null },
            title = { Text("封存失敗原因") },
            text = { Text(reason.orEmpty()) },
            confirmButton = { TextButton(onClick = { failureKey = null }) { Text("關閉") } },
            dismissButton = {
                TextButton(onClick = {
                    failureKey = null
                    onOpenOriginal(task.sourceUrl, SiteId.valueOf(task.siteId).displayName, reason.orEmpty())
                }) { Text("開啟原文") }
            },
        )
    }
    val visible = remember(tasks, query, source, completed) {
        filterArchive(tasks, query, source, completed)
    }
    var drawKey by rememberSaveable { mutableStateOf<String?>(null) }
    if (drawKey != null) {
        val drawn = visible.firstOrNull { it.postKey == drawKey && completed }
        if (drawn == null) {
            LaunchedEffect(drawKey) { drawKey = null }
        } else {
            AlertDialog(
                onDismissRequest = { drawKey = null },
                text = {
                    key(drawn.postKey) {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val cover by produceState<String?>(null, drawn.postKey) { value = viewModel.cover(drawn) }
                            if (cover != null) {
                                AsyncImage(
                                    model = cover,
                                    contentDescription = "${drawn.title}的首頁圖",
                                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                            Text(drawn.title, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "${SiteId.valueOf(drawn.siteId).displayName} · ${drawn.completedCount} 張圖片",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        drawKey = null
                        openArchive(drawn)
                    }) { Text("開啟文章") }
                },
                dismissButton = {
                    TextButton(onClick = { drawKey = null }) { Text("關閉") }
                    TextButton(
                        enabled = visible.size > 1,
                        onClick = { drawKey = drawArchive(visible, drawn.postKey)?.postKey },
                    ) { Text("重骰") }
                },
            )
        }
    }
    Scaffold(modifier = modifier.fillMaxSize(), topBar = {
        TopAppBar(title = { Text("離線封存") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        }, actions = {
            if (completed) {
                TextButton(
                    enabled = visible.isNotEmpty(),
                    onClick = { drawKey = drawArchive(visible)?.postKey },
                ) { Text("隨機抽一篇") }
            }
            if (!completed && tasks.any { it.status == "FAILED" || it.status == "PARTIAL_FAILED" }) {
                TextButton(onClick = viewModel::retryAllFailed) { Text("全部重試") }
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = if (completed) 1 else 0) {
                listOf("下載", "已下載").forEachIndexed { index, label ->
                    Tab(selected = completed == (index == 1), onClick = {
                        completed =
                            index == 1
                    }, text = { Text(label) })
                }
            }
            ArchiveFilters(query, { query = it }, source, tasks.map { it.siteId }.distinct()) { source = it }
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isNotBlank() ||
                            source != null
                        ) {
                            "沒有符合的文章"
                        } else if (completed) {
                            "尚無已下載文章"
                        } else {
                            "目前沒有下載項目"
                        },
                    )
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(152.dp),
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(visible, key = { it.postKey }) { task ->
                    val hasLocal = task.completedCount > 0
                    val cover by produceState<String?>(null, task.postKey, hasLocal) {
                        if (hasLocal) value = viewModel.cover(task)
                    }
                    val post =
                        PostSummary(
                            task.postId,
                            SiteId.valueOf(task.siteId),
                            task.boardKey,
                            task.title,
                            "",
                            task.sourceUrl,
                            cover ?: task.coverUrl,
                            coverFetchViaBrowser = cover == null && task.coverFetchViaBrowser == true,
                            imageCountHint = task.totalCount,
                        )
                    val progress = exports[task.postKey]
                    PostCoverCard(post, true, false, onClick = { openArchive(task) }) {
                        val status = when (task.status) {
                            DownloadStatus.DOWNLOADING.name -> if (task.totalCount == 0) "正在取得圖片清單" else "下載中"
                            DownloadStatus.COMPLETED.name -> "已下載"
                            DownloadStatus.PAUSED.name -> "已暫停"
                            DownloadStatus.FAILED.name -> "失敗"
                            DownloadStatus.PARTIAL_FAILED.name -> "部分失敗"
                            else -> "排隊中"
                        }
                        val (done, total) = progress ?: (task.completedCount to task.totalCount)
                        if (progress != null || !completed) {
                            LinearProgressIndicator(
                                progress = { done.toFloat() / total.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        val label = when {
                            progress != null -> "匯出中 $done/$total"
                            completed -> post.siteId.displayName
                            total == 0 -> status
                            else -> "$status $done/$total"
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (task.status.endsWith("FAILED")) {
                                TextButton(onClick = { failureKey = task.postKey }, modifier = Modifier.weight(1f)) {
                                    Text(label)
                                }
                            } else {
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            }
                            ArchiveMenu(
                                enabled = progress == null && pendingKey == null,
                                hasFiles = hasLocal,
                                retryLabel = when {
                                    task.status == DownloadStatus.PAUSED.name -> "繼續封存"
                                    task.status.endsWith("FAILED") -> "重試"
                                    else -> null
                                },
                                onAlbum = {
                                    if (Build.VERSION.SDK_INT < 29) {
                                        pendingKey = task.postKey
                                        directory.launch(null)
                                    } else {
                                        viewModel.export(task, notify) { files, update ->
                                            val count = VaultExporter.exportToMediaStore(
                                                context.contentResolver,
                                                files,
                                                task.postId,
                                                update,
                                            )
                                            "相簿已儲存 $count 個檔案"
                                        }
                                    }
                                },
                                onZip = {
                                    pendingKey = task.postKey
                                    zip.launch("${task.postId}.cbz")
                                },
                                onRetry = { viewModel.retryFailed(task.postKey) },
                                onDelete = { viewModel.deleteTask(task.postKey) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveFilters(
    query: String,
    onQuery: (String) -> Unit,
    source: String?,
    sites: List<String>,
    onSource: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(
                1f,
            ),
            singleLine = true,
            label = {
                Text("搜尋標題")
            },
        )
        Box {
            TextButton(onClick = { expanded = true }) { Text(source?.let { SiteId.valueOf(it).displayName } ?: "全部來源") }
            DropdownMenu(expanded, { expanded = false }) {
                (listOf<String?>(null) + sites).forEach { site ->
                    DropdownMenuItem(
                        text = { Text(site?.let { SiteId.valueOf(it).displayName } ?: "全部來源") },
                        onClick = {
                            expanded = false
                            onSource(site)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveMenu(
    enabled: Boolean,
    hasFiles: Boolean,
    retryLabel: String?,
    onAlbum: () -> Unit,
    onZip: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    fun select(action: () -> Unit) {
        expanded = false
        action()
    }
    Box {
        IconButton(enabled = enabled, onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, "封存操作") }
        DropdownMenu(expanded, { expanded = false }) {
            if (hasFiles) {
                val label = if (Build.VERSION.SDK_INT >= 29) "匯出至相簿" else "選擇資料夾"
                DropdownMenuItem(text = { Text(label) }, onClick = { select(onAlbum) })
                DropdownMenuItem(text = { Text("匯出 CBZ") }, onClick = { select(onZip) })
            }
            if (retryLabel != null) DropdownMenuItem(text = { Text(retryLabel) }, onClick = { select(onRetry) })
            DropdownMenuItem(text = { Text("刪除封存") }, onClick = { select(onDelete) })
        }
    }
}
