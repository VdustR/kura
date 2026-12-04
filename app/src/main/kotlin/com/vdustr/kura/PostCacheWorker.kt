package com.vdustr.kura

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.source.api.RequestPriority
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.api.loadWithin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Finish cache jobs persisted by version 0.7.0 during an upgrade. */
class PostCacheWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(RequestPriority.Background) {
        val app = applicationContext as KuraApplication
        val summary = Json.decodeFromString<PostSummary>(requireNotNull(inputData.getString("post")))
        val source = app.siteSources.getValue(summary.siteId)
        val result = loadWithin(90_000L) { source.fetchPostDetail(summary) }
        if (result !is SourceResult.Success || result.data.mediaItems.isEmpty()) return@withContext Result.failure()
        try {
            for (item in result.data.mediaItems) app.warmOriginal(summary, item)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure()
        }
    }
}
