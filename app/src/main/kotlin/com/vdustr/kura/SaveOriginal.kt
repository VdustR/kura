package com.vdustr.kura

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberSaveOriginal(app: KuraApplication, summary: PostSummary): (MediaItem) -> Unit {
    var pending by androidx.compose.runtime.saveable.rememberSaveable(summary.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val item = pending?.let { kotlinx.serialization.json.Json.decodeFromString<MediaItem>(it) }
            if (uri == null || item == null) {
                pending = null
            } else {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            requireNotNull(app.contentResolver.openOutputStream(uri)).use {
                                app.copyOriginal(summary, item, it)
                            }
                        }
                        Toast.makeText(app, "已儲存原始檔", Toast.LENGTH_SHORT).show()
                    } catch (failure: Exception) {
                        runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) }
                        if (failure is CancellationException) throw failure
                        Toast.makeText(app, "儲存失敗，請重試", Toast.LENGTH_SHORT).show()
                    } finally {
                        pending = null
                    }
                }
            }
        }
    return { item ->
        if (pending == null) {
            pending = kotlinx.serialization.json.Json.encodeToString(MediaItem.serializer(), item)
            val ext = Uri.parse(item.url).lastPathSegment?.substringAfterLast('.')?.lowercase()
                ?.takeIf { it in setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "mp4") } ?: "bin"
            launcher.launch("${summary.id}-${item.id}.$ext")
        }
    }
}
