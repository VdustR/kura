package com.vdustr.kura.feature.reader

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vdustr.kura.core.model.MediaItem

@Composable
internal fun ReaderOptions(
    label: String,
    tint: Color = LocalContentColor.current,
    content: @Composable (() -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, label, tint = tint) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { content { open = false } }
    }
}

@Composable
internal fun ReaderOption(label: String, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = {
        close()
        action()
    })
}

@Composable
internal fun ExcludedImagesDialog(
    items: List<MediaItem>,
    urls: List<String>,
    restore: (String) -> Unit,
    close: () -> Unit,
) {
    val positions = remember(items) { items.mapIndexed { index, item -> item.sourceUrl to index + 1 }.toMap() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("已排除的圖片") },
        text = {
            if (urls.isEmpty()) {
                Text("已還原所有圖片")
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(urls.sortedBy { positions[it] ?: Int.MAX_VALUE }, key = { it }) { url ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                positions[url]?.let { Text("第 $it 張") }
                                Text(
                                    Uri.parse(url).lastPathSegment ?: url,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { restore(url) }) { Text("還原") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("關閉") } },
    )
}
