package com.vdustr.kura

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.api.loadWithin
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

class PostCacheWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as KuraApplication
        val summary = Json.decodeFromString<PostSummary>(requireNotNull(inputData.getString("post")))
        val source = app.siteSources.getValue(summary.siteId)
        val result = loadWithin(90_000L) { source.fetchPostDetail(summary) }
        if (result !is SourceResult.Success || result.data.mediaItems.isEmpty()) return Result.failure()
        return try {
            for (item in result.data.mediaItems) app.warmOriginal(summary, item)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure()
        }
    }

    companion object {
        private const val TAG = "article-cache"

        fun observe(context: Context) = WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG)

        fun enqueue(context: Context, summary: PostSummary): androidx.work.Operation {
            val key = "post:${summary.siteId.name}:${summary.id}"
            val post = summary.copy(title = summary.title.take(200), coverUrl = null, author = "")
            val work = OneTimeWorkRequestBuilder<PostCacheWorker>().addTag(TAG).addTag(key)
                .setInputData(workDataOf("post" to Json.encodeToString(PostSummary.serializer(), post))).build()
            return WorkManager.getInstance(context).enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, work)
        }
    }
}
