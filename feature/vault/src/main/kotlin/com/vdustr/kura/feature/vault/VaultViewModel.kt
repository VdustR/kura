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
import com.vdustr.kura.core.model.isGalleryMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class VaultViewModel(
    private val downloadDao: DownloadDao,
    private val downloadManager: PostDownloadManager,
    private val vaultStorage: VaultStorage,
) : ViewModel() {

    val tasks = downloadDao.observeAllTasks()

    private val exporting = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Pair<Int, Int>>>(emptyMap())
    val exports: StateFlow<Map<String, Pair<Int, Int>>> = exporting

    fun export(postKey: String, notify: (String) -> Unit, action: suspend (List<File>, (Int, Int) -> Unit) -> String) {
        if (postKey in exporting.value) return
        exporting.update { it + (postKey to (0 to 0)) }
        viewModelScope.launch {
            try {
                val task = requireNotNull(downloadDao.getTask(postKey)) { "這篇封存已刪除" }
                val files = getLocalFiles(task)
                require(files.isNotEmpty()) { "沒有可匯出的圖片" }
                exporting.update { it + (postKey to (0 to files.size)) }
                notify(action(files) { done, total -> exporting.update { it + (postKey to (done to total)) } })
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify("匯出中斷：${failure.localizedMessage}")
            } finally {
                exporting.update { it - postKey }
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

    fun deleteTask(postKey: String, notify: (String) -> Unit, onDeleted: () -> Unit) {
        viewModelScope.launch {
            try {
                downloadManager.deleteArchivedPost(postKey)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify("刪除封存失敗：${failure.localizedMessage}")
                return@launch
            }
            onDeleted()
        }
    }

    suspend fun loadOfflineDetail(task: DownloadTaskEntity): PostDetail? {
        val siteId = runCatching { SiteId.valueOf(task.siteId) }.getOrNull() ?: return null
        val mediaItems = withContext(Dispatchers.IO) {
            val local = vaultStorage.listLocalMediaFiles(siteId, task.postId).associateBy { it.name }
            downloadDao.getItemsForTask(task.postKey).filter { isGalleryMedia(siteId, it.url) }.map { item ->
                MediaItem(
                    id = item.mediaId,
                    originalUrl = item.url,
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
            val excluded = downloadDao.observeExcludedImages(task.postKey).first().toSet()
            downloadDao.getItemsForTask(task.postKey).filter {
                it.url !in excluded && isGalleryMedia(siteId, it.url)
            }.mapNotNull { item ->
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
