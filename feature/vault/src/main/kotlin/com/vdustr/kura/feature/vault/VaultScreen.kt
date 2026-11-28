package com.vdustr.kura.feature.vault

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.download.VaultExporter
import com.vdustr.kura.core.model.PostDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val HairlineDivider = Color(0xFF252932)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    onOpenOfflinePost: (PostDetail) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tasks by viewModel.tasks.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportTask by remember { mutableStateOf<DownloadTaskEntity?>(null) }

    fun exportFiles(action: suspend () -> String) {
        scope.launch {
            val message = try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                "匯出中斷：${failure.localizedMessage}"
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    val createZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"),
    ) { uri ->
        val task = pendingExportTask
        pendingExportTask = null
        if (uri != null && task != null) {
            exportFiles {
                VaultExporter.exportToZip(context.contentResolver, uri, viewModel.getLocalFiles(task))
                "已匯出封存檔"
            }
        }
    }
    val directoryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val task = pendingExportTask
        pendingExportTask = null
        if (tree != null && task != null) {
            exportFiles {
                val count = VaultExporter.exportToDirectory(
                    context.contentResolver,
                    tree,
                    viewModel.getLocalFiles(task),
                )
                "已匯出 $count 個檔案至所選資料夾"
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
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
                    Text(
                        text = "離線 Vault",
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        if (tasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "尚未封存任何文章\n可在文章閱讀器右上角點擊「封存下載」",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(innerPadding),
            ) {
                items(items = tasks, key = { it.postKey }) { task ->
                    VaultTaskCard(
                        task = task,
                        onOpen = {
                            scope.launch {
                                viewModel.loadOfflineDetail(task)?.let(onOpenOfflinePost)
                            }
                        },
                        onRetry = { viewModel.retryFailed(task.postKey) },
                        onExportCbz = {
                            pendingExportTask = task
                            createZipLauncher.launch("${task.postId}.cbz")
                        },
                        onExportGallery = {
                            if (Build.VERSION.SDK_INT < 29) {
                                pendingExportTask = task
                                directoryLauncher.launch(null)
                            } else {
                                exportFiles {
                                    val count = VaultExporter.exportToMediaStore(
                                        context.contentResolver,
                                        viewModel.getLocalFiles(task),
                                        task.postId,
                                    )
                                    "已匯出 $count 個檔案至相簿"
                                }
                            }
                        },
                        onDelete = { viewModel.deleteTask(task.postKey) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultTaskCard(
    task: DownloadTaskEntity,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    onExportCbz: () -> Unit,
    onExportGallery: () -> Unit,
    onDelete: () -> Unit,
) {
    val statusLabel = when (task.status) {
        DownloadStatus.COMPLETED.name -> "離線封存 (Offline)"
        DownloadStatus.DOWNLOADING.name -> "下載中"
        DownloadStatus.PARTIAL_FAILED.name -> "部分失敗"
        DownloadStatus.FAILED.name -> "下載失敗"
        else -> "排隊中"
    }

    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, HairlineDivider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text(statusLabel) },
                )
                Text(
                    text = "${task.completedCount} / ${task.totalCount}",
                    style = MaterialTheme.typography.labelLarge.merge(
                        TextStyle(fontFeatureSettings = "tnum"),
                    ),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (task.totalCount > 0 && task.status != DownloadStatus.COMPLETED.name) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (task.completedCount.toFloat() / task.totalCount).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (task.status == DownloadStatus.PARTIAL_FAILED.name || task.status == DownloadStatus.FAILED.name) {
                    OutlinedButton(onClick = onRetry) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("重試")
                    }
                }
                if (task.completedCount > 0) {
                    OutlinedButton(onClick = onExportCbz) {
                        Icon(Icons.Default.Archive, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("CBZ")
                    }
                    OutlinedButton(onClick = onExportGallery) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (Build.VERSION.SDK_INT >= 29) "相簿" else "選擇資料夾")
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "刪除封存",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
