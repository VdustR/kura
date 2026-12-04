package com.vdustr.kura.core.download

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

class PostDownloadManager(
    private val context: Context,
    private val database: KuraDatabase,
    private val vaultStorage: VaultStorage,
) {
    private val dao = database.downloadDao()

    private val enqueueLock = kotlinx.coroutines.sync.Mutex()

    suspend fun requestArchive(summary: com.vdustr.kura.core.model.PostSummary, detail: PostDetail? = null) =
        enqueueLock.withLock {
            val key = postKey(summary.siteId, summary.id)
            val existing = dao.getTask(key)
            if (existing?.status in setOf("QUEUED", "DOWNLOADING", "COMPLETED")) return@withLock
            val now = System.currentTimeMillis()
            if (existing != null) {
                dao.upsertTask(existing.copy(status = DownloadStatus.QUEUED.name, updatedAtMs = now))
            } else if (detail != null && detail.mediaItems.isNotEmpty()) {
                saveDetail(detail)
            } else {
                dao.upsertTask(
                    DownloadTaskEntity(
                        key, summary.siteId.name, summary.boardKey, summary.id, summary.title, summary.url,
                        summary.coverUrl, 0, 0, DownloadStatus.QUEUED.name, now, now, summary.coverFetchViaBrowser,
                    ),
                )
            }
            scheduleWorker(key, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

    suspend fun pause(postKey: String) = enqueueLock.withLock {
        if (dao.pause(postKey) > 0) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                WorkManager.getInstance(context).cancelUniqueWork("kura_dl_$postKey").result.get()
            }
        }
    }

    suspend fun prepareIfActive(detail: PostDetail) = enqueueLock.withLock {
        val key = postKey(detail.summary.siteId, detail.summary.id)
        val task = dao.getTask(key)
        if (task != null && task.status in setOf("QUEUED", "DOWNLOADING") && task.totalCount == 0) saveDetail(detail)
    }

    private suspend fun saveDetail(detail: PostDetail) {
        val summary = detail.summary
        val postKey = postKey(summary.siteId, summary.id)
        val now = System.currentTimeMillis()
        val existing = dao.getTask(postKey)
        val existingItems = dao.getItemsForTask(postKey).associateBy { it.mediaId }

        val items = detail.mediaItems.mapIndexed { index, media ->
            val prev = existingItems[media.id]
            val alreadyCompleted = prev?.status == DownloadStatus.COMPLETED.name &&
                vaultStorage.findLocalMediaFile(summary.siteId, summary.id, media.id) != null
            DownloadItemEntity(
                itemKey = "$postKey:${media.id}",
                postKey = postKey,
                mediaId = media.id,
                itemIndex = index,
                url = media.url,
                refererPolicy = media.refererPolicy.name,
                fetchViaBrowser = media.fetchViaBrowser,
                localFileName = if (alreadyCompleted) prev?.localFileName else null,
                status = if (alreadyCompleted) DownloadStatus.COMPLETED.name else DownloadStatus.QUEUED.name,
                errorMessage = null,
            )
        }

        val completed = items.count { it.status == DownloadStatus.COMPLETED.name }
        val status = if (items.isNotEmpty() && completed == items.size) {
            DownloadStatus.COMPLETED.name
        } else {
            DownloadStatus.QUEUED.name
        }

        dao.saveArchive(
            DownloadTaskEntity(
                postKey = postKey,
                siteId = summary.siteId.name,
                boardKey = summary.boardKey,
                postId = summary.id,
                title = summary.title,
                sourceUrl = summary.url,
                coverUrl = summary.coverUrl ?: detail.mediaItems.firstOrNull()?.url,
                coverFetchViaBrowser = if (summary.coverUrl == null) {
                    detail.mediaItems.firstOrNull()?.fetchViaBrowser
                } else {
                    summary.coverFetchViaBrowser
                },
                totalCount = items.size,
                completedCount = completed,
                status = status,
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now,
            ),
            items,
        )
    }

    suspend fun promoteIfPending(item: DownloadItemEntity, copy: (DownloadTaskEntity) -> java.io.File?) =
        enqueueLock.withLock {
            val current = dao.getTask(item.postKey) ?: return@withLock
            if (current.status !in setOf("QUEUED", "DOWNLOADING")) return@withLock
            val file = copy(current) ?: return@withLock
            dao.recordSaved(item, file.name)
        }

    suspend fun resumePending() = enqueueLock.withLock {
        dao.observeActiveTasks().first().forEach { scheduleWorker(it.postKey) }
    }

    suspend fun retryFailedItems(postKey: String) = enqueueLock.withLock {
        val task = dao.getTask(postKey) ?: return@withLock
        if (task.status !in setOf("FAILED", "PARTIAL_FAILED", "PAUSED")) return@withLock
        requeue(task)
    }

    suspend fun retryAllFailed() = enqueueLock.withLock {
        dao.observeAllTasks().first()
            .filter { it.status == "FAILED" || it.status == "PARTIAL_FAILED" }
            .forEach { requeue(it) }
    }

    private suspend fun requeue(task: DownloadTaskEntity) {
        dao.upsertTask(task.copy(status = DownloadStatus.QUEUED.name, updatedAtMs = System.currentTimeMillis()))
        scheduleWorker(task.postKey, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    suspend fun deleteArchivedPost(postKey: String) = enqueueLock.withLock {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            WorkManager.getInstance(context).cancelUniqueWork("kura_dl_$postKey").result.get()
        }
        val task = dao.getTask(postKey)
        if (task != null) {
            runCatching { SiteId.valueOf(task.siteId) }.getOrNull()?.let { siteId ->
                val removed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    vaultStorage.deletePost(siteId, task.postId)
                }
                if (!removed) throw java.io.IOException("無法刪除所有封存檔案，請重試")
            }
        }
        dao.deleteArchiveRows(postKey)
    }

    private suspend fun scheduleWorker(postKey: String, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val work = OneTimeWorkRequestBuilder<PostDownloadWorker>()
            .apply {
                if (android.os.Build.VERSION.SDK_INT >= 31 && policy == ExistingWorkPolicy.APPEND_OR_REPLACE) {
                    setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .setInputData(Data.Builder().putString(PostDownloadWorker.KEY_POST_KEY, postKey).build())
            .build()
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                WorkManager.getInstance(context).enqueueUniqueWork("kura_dl_$postKey", policy, work).result.get()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: java.util.concurrent.ExecutionException) {
            dao.finishAttempt(postKey, failure.cause?.localizedMessage ?: failure.localizedMessage)
        }
    }

    companion object {
        fun postKey(siteId: SiteId, postId: String): String = "${siteId.name}:$postId"
    }
}
