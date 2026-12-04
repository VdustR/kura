package com.vdustr.kura.core.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.RequestPriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

interface DownloadDependenciesProvider {
    val database: KuraDatabase
    val vaultStorage: VaultStorage
    suspend fun promoteCachedItem(item: DownloadItemEntity)
    suspend fun prepareArchive(task: DownloadTaskEntity): String?
    suspend fun archiveMedia(task: DownloadTaskEntity, item: DownloadItemEntity): File
}

class PostDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(RequestPriority.Background) {
        val provider = applicationContext as DownloadDependenciesProvider
        val dao = provider.database.downloadDao()
        val task = inputData.getString(KEY_POST_KEY)?.let { dao.getTask(it) } ?: return@withContext Result.success()
        albumLanes.run(task.sourceUrl) {
            try {
                val current = dao.getTask(task.postKey) ?: return@run Result.success()
                if (current.status !in setOf("QUEUED", "DOWNLOADING")) return@run Result.success()
                setForeground(notification(current, current.completedCount))
                if (current.totalCount == 0) {
                    if (dao.setActiveStatus(task.postKey, "DOWNLOADING") == 0) return@run Result.success()
                    val reason = provider.prepareArchive(current)
                    if (reason != null && dao.getTask(task.postKey)?.totalCount == 0) {
                        dao.finishAttempt(task.postKey, reason)
                        return@run Result.failure()
                    }
                }
                val ready = dao.getTask(task.postKey) ?: return@run Result.success()
                if (ready.status !in setOf("QUEUED", "DOWNLOADING")) return@run Result.success()
                check(ready.totalCount > 0)
                download(provider, ready)
            } catch (cancelled: CancellationException) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    dao.setActiveStatus(task.postKey, "QUEUED")
                }
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w(
                    "KuraArchive",
                    "Archive worker interrupted on attempt ${runAttemptCount + 1}",
                    failure,
                )
                if (runAttemptCount < 2) {
                    dao.setActiveStatus(task.postKey, "QUEUED")
                    Result.retry()
                } else {
                    dao.finishAttempt(task.postKey, failure.localizedMessage)
                    Result.failure()
                }
            }
        }
    }

    private suspend fun download(provider: DownloadDependenciesProvider, task: DownloadTaskEntity): Result {
        val dao = provider.database.downloadDao()
        val site = SiteId.valueOf(task.siteId)
        if (dao.setActiveStatus(task.postKey, "DOWNLOADING") == 0) return Result.success()
        val items = dao.getItemsForTask(task.postKey)
        // Commit available originals before a slow network miss can hold up this album.
        for (item in items) {
            if (item.status != DownloadStatus.COMPLETED.name) provider.promoteCachedItem(item)
        }
        for (item in dao.getItemsForTask(task.postKey)) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val current = dao.getTask(task.postKey) ?: return Result.success()
            if (current.status != DownloadStatus.DOWNLOADING.name) return Result.success()
            val local = provider.vaultStorage.findLocalMediaFile(site, task.postId, item.mediaId)
            if (local != null && item.status == "COMPLETED") continue
            try {
                val file = local ?: provider.archiveMedia(task, item)
                dao.recordSaved(item, file.name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // A reader may have saved this original while the network transfer failed.
                val saved = provider.vaultStorage.findLocalMediaFile(site, task.postId, item.mediaId)
                if (saved != null) {
                    dao.recordSaved(item, saved.name)
                } else {
                    dao.updateItemStatus(item.itemKey, DownloadStatus.FAILED.name, null, failure.message)
                }
            }
            setForeground(notification(task, dao.savedCount(task.postKey)))
        }
        dao.finishAttempt(task.postKey)
        return Result.success()
    }

    private fun notification(task: DownloadTaskEntity, completed: Int): ForegroundInfo {
        val channel = "downloads"
        applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "下載", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(task.title)
            .setContentText(if (task.totalCount == 0) "正在取得圖片清單" else "下載中 · $completed / ${task.totalCount}")
            .setProgress(task.totalCount, completed, task.totalCount == 0)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id.hashCode(), notification)
        }
    }

    companion object {
        private val albumLanes = SiteTransferQueue()
        const val KEY_POST_KEY = "post_key"
    }
}
