package com.vdustr.kura

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.vdustr.kura.core.database.DownloadTaskEntity

@Composable
internal fun ArchiveButton(task: DownloadTaskEntity?, onPause: () -> Unit, onStart: () -> Unit) {
    val active = task?.status in setOf("QUEUED", "DOWNLOADING")
    val done = task?.status == "COMPLETED"
    val count = if (task != null && task.totalCount > 0) "，已封存 ${task.completedCount} / ${task.totalCount} 張" else ""
    val state = when (task?.status) {
        "QUEUED" -> "排隊中"
        "DOWNLOADING" -> "封存中"
        "COMPLETED" -> "已封存"
        "PAUSED" -> "已暫停"
        "PARTIAL_FAILED", "FAILED" -> "封存失敗"
        else -> "尚未封存"
    }
    IconButton(
        enabled = !done,
        onClick = if (active) onPause else onStart,
        modifier = Modifier.semantics { stateDescription = state + count },
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (active) {
                if (task!!.totalCount > 0 && (task.status == "DOWNLOADING" || task.completedCount > 0)) {
                    CircularProgressIndicator(
                        progress = { task.completedCount.toFloat() / task.totalCount },
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                }
                Icon(Icons.Default.Pause, "暫停封存", Modifier.size(16.dp))
            } else {
                when (task?.status) {
                    "COMPLETED" -> Icon(Icons.Default.CheckCircle, "已封存", tint = MaterialTheme.colorScheme.primary)
                    "PAUSED" -> Icon(Icons.Default.PlayArrow, "繼續封存")
                    "PARTIAL_FAILED", "FAILED" -> Icon(Icons.Default.Refresh, "重試封存")
                    else -> Icon(Icons.Default.Download, "整篇封存")
                }
            }
        }
    }
}
