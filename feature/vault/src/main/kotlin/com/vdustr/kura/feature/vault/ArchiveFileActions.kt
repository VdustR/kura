package com.vdustr.kura.feature.vault

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.download.VaultExporter

class ArchiveFileActions(
    val pickerOpen: Boolean,
    val album: (DownloadTaskEntity) -> Unit,
    val zip: (DownloadTaskEntity) -> Unit,
    val delete: (DownloadTaskEntity) -> Unit,
)

@Composable
fun rememberArchiveFileActions(
    viewModel: VaultViewModel,
    tasks: List<DownloadTaskEntity>,
    onDeleted: (String) -> Unit,
): ArchiveFileActions {
    val context = LocalContext.current
    var pendingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    val notify: (String) -> Unit = { Toast.makeText(context.applicationContext, it, Toast.LENGTH_SHORT).show() }
    val zip =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"),
        ) { uri ->
            val key = pendingKey
            pendingKey = null
            if (key != null && uri != null) {
                viewModel.export(key, notify) { files, progress ->
                    VaultExporter.exportToZip(context.contentResolver, uri, files, progress)
                    "已匯出封存檔"
                }
            }
        }
    val directory = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val key = pendingKey
        pendingKey = null
        if (key != null && tree != null) {
            viewModel.export(key, notify) { files, progress ->
                val count = VaultExporter.exportToDirectory(context.contentResolver, tree, files, progress)
                "已匯出 $count 個檔案至所選資料夾"
            }
        }
    }
    tasks.firstOrNull { it.postKey == deleteKey }?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteKey = null },
            title = { Text("刪除這篇封存？") },
            text = { Text("「${task.title}」下載到裝置的圖片將一併刪除。") },
            dismissButton = { TextButton(onClick = { deleteKey = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    deleteKey = null
                    viewModel.deleteTask(task.postKey, notify) { onDeleted(task.postKey) }
                }) { Text("確認刪除", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    return ArchiveFileActions(
        pickerOpen = pendingKey != null,
        album = { task ->
            if (Build.VERSION.SDK_INT < 29) {
                pendingKey = task.postKey
                directory.launch(null)
            } else {
                viewModel.export(task.postKey, notify) { files, update ->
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
        zip = { task ->
            pendingKey = task.postKey
            zip.launch("${task.postId}.cbz")
        },
        delete = { task -> deleteKey = task.postKey },
    )
}

@Composable
fun ArchiveFileMenuItems(task: DownloadTaskEntity, actions: ArchiveFileActions, enabled: Boolean, close: () -> Unit) {
    fun run(action: (DownloadTaskEntity) -> Unit) {
        close()
        action(task)
    }
    val available = enabled && !actions.pickerOpen
    if (task.completedCount > 0) {
        DropdownMenuItem(
            text = { Text(if (Build.VERSION.SDK_INT >= 29) "匯出至相簿" else "匯出至資料夾") },
            enabled = available,
            onClick = { run(actions.album) },
        )
        DropdownMenuItem(text = { Text("匯出 CBZ") }, enabled = available, onClick = { run(actions.zip) })
    }
    DropdownMenuItem(
        text = { Text("刪除封存", color = MaterialTheme.colorScheme.error) },
        enabled = available,
        onClick = { run(actions.delete) },
    )
}
