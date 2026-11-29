package com.vdustr.kura.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vdustr.kura.core.database.DownloadDao
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.download.PostDownloadManager
import com.vdustr.kura.core.download.VaultStorage
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class VaultViewModel(
    private val downloadDao: DownloadDao,
    private val downloadManager: PostDownloadManager,
    private val vaultStorage: VaultStorage,
) : ViewModel() {

    val tasks: StateFlow<List<DownloadTaskEntity>> = downloadDao.observeAllTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val exporting = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Pair<Int, Int>>>(emptyMap())
    val exports: StateFlow<Map<String, Pair<Int, Int>>> = exporting

    fun export(
        task: DownloadTaskEntity,
        notify: (String) -> Unit,
        action: suspend (List<File>, (Int, Int) -> Unit) -> String,
    ) {
        if (task.postKey in exporting.value) return
        exporting.update { it + (task.postKey to (0 to task.completedCount)) }
        viewModelScope.launch {
            try {
                val files = getLocalFiles(task)
                require(files.isNotEmpty()) { "找不到封存檔案" }
                notify(action(files) { done, total -> exporting.update { it + (task.postKey to (done to total)) } })
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify("匯出中斷：${failure.localizedMessage}")
            } finally {
                exporting.update { it - task.postKey }
            }
        }
    }

    suspend fun cover(task: DownloadTaskEntity): String? =
        archivedFiles(task, SiteId.valueOf(task.siteId)).firstOrNull()?.second?.toURI()?.toASCIIString()

    fun retryFailed(postKey: String) {
        viewModelScope.launch {
            downloadManager.retryFailedItems(postKey)
        }
    }

    suspend fun failureReason(task: DownloadTaskEntity): String =
        task.failureReason?.takeIf { it.isNotBlank() } ?: downloadDao.firstItemFailure(task.postKey)
            ?: "沒有詳細錯誤資訊，可開啟原文查看。"

    fun retryAllFailed() {
        viewModelScope.launch { downloadManager.retryAllFailed() }
    }

    fun deleteTask(postKey: String) {
        viewModelScope.launch {
            downloadManager.deleteArchivedPost(postKey)
        }
    }

    suspend fun loadOfflineDetail(task: DownloadTaskEntity): PostDetail? {
        val siteId = runCatching { SiteId.valueOf(task.siteId) }.getOrNull() ?: return null
        val mediaItems = withContext(Dispatchers.IO) {
            val local = vaultStorage.listLocalMediaFiles(siteId, task.postId).associateBy { it.name }
            downloadDao.getItemsForTask(task.postKey).map { item ->
                MediaItem(
                    id = item.mediaId,
                    url = item.localFileName?.let(local::get)?.toURI()?.toASCIIString() ?: item.url,
                    refererPolicy = com.vdustr.kura.core.model.RefererPolicy.valueOf(item.refererPolicy),
                    fetchViaBrowser = item.fetchViaBrowser == true,
                )
            }
        }
        return PostDetail(
            summary = PostSummary(
                id = task.postId,
                siteId = siteId,
                boardKey = task.boardKey,
                title = task.title,
                author = "",
                url = task.sourceUrl,
                coverUrl = mediaItems.firstOrNull()?.url,
                imageCountHint = mediaItems.size,
            ),
            mediaItems = mediaItems,
        )
    }

    suspend fun getLocalFiles(task: DownloadTaskEntity): List<File> {
        val siteId = runCatching { SiteId.valueOf(task.siteId) }.getOrNull() ?: return emptyList()
        return archivedFiles(task, siteId).map { it.second }
    }

    private suspend fun archivedFiles(task: DownloadTaskEntity, siteId: SiteId): List<Pair<String, File>> =
        withContext(Dispatchers.IO) {
            val filesByName = vaultStorage.listLocalMediaFiles(siteId, task.postId).associateBy { it.name }
            downloadDao.getItemsForTask(task.postKey).mapNotNull { item ->
                item.localFileName?.let(filesByName::get)?.let { item.mediaId to it }
            }
        }

    companion object {
        fun factory(
            downloadDao: DownloadDao,
            downloadManager: PostDownloadManager,
            vaultStorage: VaultStorage,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                VaultViewModel(downloadDao, downloadManager, vaultStorage) as T
        }
    }
}
