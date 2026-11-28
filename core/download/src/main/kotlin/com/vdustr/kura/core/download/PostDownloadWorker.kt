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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import java.io.File

interface DownloadDependenciesProvider {
    val database: KuraDatabase
    val vaultStorage: VaultStorage
    suspend fun prepareArchive(task: DownloadTaskEntity)
    suspend fun archiveMedia(task: DownloadTaskEntity, item: DownloadItemEntity): File
}

class PostDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val provider = applicationContext as DownloadDependenciesProvider
        val dao = provider.database.downloadDao()
        val task = inputData.getString(KEY_POST_KEY)?.let { dao.getTask(it) } ?: return Result.success()
        return albumLanes.run(task.sourceUrl) {
            val current = dao.getTask(task.postKey) ?: return@run Result.success()
            if (current.status !in setOf("QUEUED", "DOWNLOADING")) return@run Result.success()
            if (current.totalCount == 0) {
                try {
                    provider.prepareArchive(current)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    dao.updateProgress(task.postKey, 0, DownloadStatus.FAILED.name, System.currentTimeMillis())
                    return@run Result.failure()
                }
            }
            val ready = dao.getTask(task.postKey) ?: return@run Result.success()
            if (ready.status !in setOf("QUEUED", "DOWNLOADING")) return@run Result.success()
            if (ready.totalCount == 0) {
                dao.updateProgress(task.postKey, 0, DownloadStatus.FAILED.name, System.currentTimeMillis())
                return@run Result.failure()
            }
            download(provider, ready)
        }
    }

    private suspend fun download(provider: DownloadDependenciesProvider, task: DownloadTaskEntity): Result {
        val dao = provider.database.downloadDao()
        val site = SiteId.valueOf(task.siteId)
        val items = dao.getItemsForTask(task.postKey)
        val pending = items.filter {
            it.status != DownloadStatus.COMPLETED.name ||
                provider.vaultStorage.findLocalMediaFile(site, task.postId, it.mediaId) == null
        }
        var completed = items.size - pending.size
        suspend fun progress() {
            dao.updateProgress(task.postKey, completed, DownloadStatus.DOWNLOADING.name, System.currentTimeMillis())
            setForeground(notification(task, completed))
        }
        progress()
        for (item in pending) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (dao.getTask(task.postKey)?.status != DownloadStatus.DOWNLOADING.name) return Result.success()
            try {
                val file = provider.vaultStorage.findLocalMediaFile(site, task.postId, item.mediaId)
                    ?: provider.archiveMedia(task, item)
                dao.updateItemStatus(item.itemKey, DownloadStatus.COMPLETED.name, file.name, null)
                completed++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                dao.updateItemStatus(item.itemKey, DownloadStatus.FAILED.name, null, failure.message)
            }
            progress()
        }
        val status = when (completed) {
            items.size -> DownloadStatus.COMPLETED
            0 -> DownloadStatus.FAILED
            else -> DownloadStatus.PARTIAL_FAILED
        }
        dao.updateProgress(task.postKey, completed, status.name, System.currentTimeMillis())
        return Result.success()
    }

    private fun notification(task: DownloadTaskEntity, completed: Int): ForegroundInfo {
        val channel = "downloads"
        applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "下載", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(task.title)
            .setContentText("下載中 · $completed / ${task.totalCount}")
            .setProgress(task.totalCount, completed, false)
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
