package com.vdustr.kura.core.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.RefererPolicyInterceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream

interface DownloadDependenciesProvider {
    val database: KuraDatabase
    val vaultStorage: VaultStorage
    val okHttpClient: OkHttpClient

    fun readCachedMediaBytes(url: String): ByteArray? = null

    suspend fun fetchMediaViaBrowser(url: String, refererUrl: String?): ByteArray? = null
}

class PostDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? DownloadDependenciesProvider
            ?: return Result.failure()
        val postKey = inputData.getString(KEY_POST_KEY) ?: return Result.failure()

        val dao = provider.database.downloadDao()
        val task = dao.getTask(postKey) ?: return Result.failure()
        val siteId = runCatching { SiteId.valueOf(task.siteId) }.getOrNull() ?: return Result.failure()
        val items = dao.getItemsForTask(postKey)

        dao.upsertTask(
            task.copy(
                status = DownloadStatus.DOWNLOADING.name,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )

        var completedCount = 0
        var failedCount = 0

        for (item in items) {
            val existingLocal = provider.vaultStorage.findLocalMediaFile(siteId, task.postId, item.mediaId)
            if (existingLocal != null && item.status == DownloadStatus.COMPLETED.name) {
                completedCount++
                continue
            }

            dao.updateItemStatus(item.itemKey, DownloadStatus.DOWNLOADING.name, item.localFileName, null)
            try {
                val cachedBytes = provider.readCachedMediaBytes(item.url)?.takeIf { it.isNotEmpty() }
                if (cachedBytes != null) {
                    val ext = guessExtension(item.url, null)
                    val savedFile = provider.vaultStorage.writeMediaAtomically(
                        siteId = siteId,
                        postId = task.postId,
                        itemIndex = item.itemIndex,
                        mediaId = item.mediaId,
                        extension = ext,
                        input = ByteArrayInputStream(cachedBytes),
                    )
                    dao.updateItemStatus(
                        itemKey = item.itemKey,
                        status = DownloadStatus.COMPLETED.name,
                        localFileName = savedFile.name,
                        errorMessage = null,
                    )
                    completedCount++
                } else {
                    val request = Request.Builder()
                        .url(item.url)
                        .header(RefererPolicyInterceptor.HEADER_REFERER_POLICY, item.refererPolicy)
                        .build()

                    val okHttpSaved = runCatching {
                        provider.okHttpClient.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) {
                                throw IllegalStateException("HTTP ${response.code}")
                            }
                            val body = response.body ?: throw IllegalStateException("Empty body")
                            val ext = guessExtension(item.url, response.header("Content-Type"))
                            provider.vaultStorage.writeMediaAtomically(
                                siteId = siteId,
                                postId = task.postId,
                                itemIndex = item.itemIndex,
                                mediaId = item.mediaId,
                                extension = ext,
                                input = body.byteStream(),
                            )
                        }
                    }.getOrNull()

                    val savedFile = if (okHttpSaved != null) {
                        okHttpSaved
                    } else {
                        val browserBytes = provider.fetchMediaViaBrowser(item.url, task.sourceUrl)
                            ?.takeIf { it.isNotEmpty() }
                            ?: throw IllegalStateException("Download failed via OkHttp and WebView")
                        val ext = guessExtension(item.url, null)
                        provider.vaultStorage.writeMediaAtomically(
                            siteId = siteId,
                            postId = task.postId,
                            itemIndex = item.itemIndex,
                            mediaId = item.mediaId,
                            extension = ext,
                            input = ByteArrayInputStream(browserBytes),
                        )
                    }
                    dao.updateItemStatus(
                        itemKey = item.itemKey,
                        status = DownloadStatus.COMPLETED.name,
                        localFileName = savedFile.name,
                        errorMessage = null,
                    )
                    completedCount++
                }
            } catch (e: Exception) {
                dao.updateItemStatus(
                    itemKey = item.itemKey,
                    status = DownloadStatus.FAILED.name,
                    localFileName = null,
                    errorMessage = e.message ?: "Download failed",
                )
                failedCount++
            }

            dao.upsertTask(
                task.copy(
                    completedCount = completedCount,
                    status = DownloadStatus.DOWNLOADING.name,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }

        val finalStatus = when {
            failedCount == 0 -> DownloadStatus.COMPLETED
            completedCount > 0 -> DownloadStatus.PARTIAL_FAILED
            else -> DownloadStatus.FAILED
        }
        dao.upsertTask(
            task.copy(
                completedCount = completedCount,
                status = finalStatus.name,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )

        return Result.success()
    }

    private fun guessExtension(url: String, contentType: String?): String {
        val cleanUrl = url.substringBefore('?').lowercase()
        return when {
            cleanUrl.endsWith(".png") || contentType?.contains("png") == true -> "png"
            cleanUrl.endsWith(".webp") || contentType?.contains("webp") == true -> "webp"
            cleanUrl.endsWith(".gif") || contentType?.contains("gif") == true -> "gif"
            cleanUrl.endsWith(".mp4") || contentType?.contains("mp4") == true -> "mp4"
            else -> "jpg"
        }
    }

    companion object {
        const val KEY_POST_KEY = "post_key"
    }
}
