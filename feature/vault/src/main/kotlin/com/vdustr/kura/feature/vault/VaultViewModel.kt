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
import com.vdustr.kura.core.model.RefererPolicy
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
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

    fun retryFailed(postKey: String) {
        viewModelScope.launch {
            downloadManager.retryFailedItems(postKey)
        }
    }

    fun deleteTask(postKey: String) {
        viewModelScope.launch {
            downloadManager.deleteArchivedPost(postKey)
        }
    }

    suspend fun loadOfflineDetail(task: DownloadTaskEntity): PostDetail? {
        val siteId = runCatching { SiteId.valueOf(task.siteId) }.getOrNull() ?: return null
        val items = downloadDao.getItemsForTask(task.postKey)
        val mediaItems = items.map { item ->
            MediaItem(
                id = item.mediaId,
                url = item.url,
                refererPolicy = runCatching { RefererPolicy.valueOf(item.refererPolicy) }
                    .getOrDefault(RefererPolicy.NONE),
            )
        }
        return PostDetail(
            summary = PostSummary(
                id = task.postId,
                siteId = siteId,
                boardKey = task.boardKey,
                title = task.title,
                author = "",
                url = task.sourceUrl,
                coverUrl = task.coverUrl,
                imageCountHint = task.totalCount,
            ),
            mediaItems = mediaItems,
        )
    }

    suspend fun getLocalFiles(task: DownloadTaskEntity): List<File> = withContext(Dispatchers.IO) {
        val siteId = runCatching { SiteId.valueOf(task.siteId) }.getOrNull() ?: return@withContext emptyList()
        val filesByName = vaultStorage.listLocalMediaFiles(siteId, task.postId).associateBy { it.name }
        downloadDao.getItemsForTask(task.postKey).mapNotNull { item -> filesByName[item.localFileName] }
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
