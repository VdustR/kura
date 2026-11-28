package com.vdustr.kura

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BackupState(
    val busy: Boolean = false,
    val message: String = "",
    val restored: Boolean = false,
    val confirming: Boolean = false,
)

internal class BackupViewModel : ViewModel() {
    val state = MutableStateFlow(BackupState())
    private var decision: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    fun confirm(accept: Boolean) {
        decision?.complete(accept)
    }
    fun run(app: KuraApplication, uri: Uri, restore: Boolean) {
        if (state.value.busy || state.value.restored) return
        state.value = BackupState(true, if (restore) "正在驗證並還原…" else "正在匯出…")
        viewModelScope.launch {
            try {
                val completed = withContext(Dispatchers.IO) {
                    if (restore) {
                        requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                            LibraryBackup.restore(app, input) { data, size ->
                                withContext(Dispatchers.Main) {
                                    val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
                                    decision = answer
                                    val bytes = android.text.format.Formatter.formatFileSize(app, size)
                                    val counts = "${data.tasks.size} 篇封存、${data.files.size} 個原檔（$bytes）"
                                    state.value =
                                        BackupState(
                                            true,
                                            "$counts\n${data.bookmarks.size} 筆書籤、${data.history.size} 筆閱讀紀錄",
                                            confirming = true,
                                        )
                                    try {
                                        answer.await()
                                    } finally {
                                        decision = null
                                        state.value = BackupState(true, "正在套用…")
                                    }
                                }
                            }
                        }
                    } else {
                        requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use {
                            LibraryBackup.export(app, it)
                        }
                        true
                    }
                }
                if (!completed) {
                    state.value = BackupState(message = "已取消還原")
                    return@launch
                }
                state.value =
                    BackupState(message = if (restore) "還原完成。關閉後再開啟 Kura 即可使用還原的資料。" else "備份已匯出", restored = restore)
            } catch (e: Exception) {
                if (!restore) {
                    runCatching {
                        android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri)
                    }
                }
                if (e is CancellationException) throw e
                state.value = BackupState(message = if (restore) "還原失敗，原有資料已保留。請確認備份完整且空間足夠。" else "匯出失敗，請檢查空間與儲存位置。")
            }
        }
    }
}

@Composable
internal fun BackupDialog(app: KuraApplication, dismiss: () -> Unit) {
    val vm: BackupViewModel = viewModel()
    val state by vm.state.collectAsState()
    val activity = requireNotNull(androidx.activity.compose.LocalActivity.current)

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.run(app, it, false)
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it !=
            null
        ) {
            vm.run(app, it, true)
        }
    }
    AlertDialog(
        onDismissRequest = { if (!state.busy && !state.restored) dismiss() },
        title = { Text(if (!state.confirming) "資料備份與還原" else "取代裝置上的資料？") },
        text = {
            Column {
                if (state.confirming) {
                    Text(state.message)
                    Text("還原會取代目前的設定、書籤、閱讀紀錄與離線封存包。")
                } else {
                    if (!state.busy && !state.restored) {
                        TextButton(onClick = { export.launch("kura-backup-v1.zip") }) { Text("匯出備份") }
                        TextButton(onClick = {
                            restore.launch(arrayOf("application/zip", "application/octet-stream"))
                        }) { Text("選取備份還原") }
                    }
                    if (state.busy) LinearProgressIndicator()
                    if (state.message.isNotEmpty()) Text(state.message)
                }
            }
        },
        confirmButton = {
            when {
                state.confirming -> TextButton(onClick = { vm.confirm(true) }) { Text("取代並還原") }
                state.restored -> TextButton(onClick = {
                    activity.finishAndRemoveTask()
                    android.os.Process.killProcess(android.os.Process.myPid())
                }) { Text("關閉 Kura") }
                else -> TextButton(enabled = !state.busy, onClick = dismiss) { Text("完成") }
            }
        },
        dismissButton = { if (state.confirming) TextButton(onClick = { vm.confirm(false) }) { Text("取消") } },
    )
}
