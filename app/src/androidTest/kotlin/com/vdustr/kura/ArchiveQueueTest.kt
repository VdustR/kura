package com.vdustr.kura

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ArchiveQueueTest {
    @Test
    fun stoppedWorkerQueuesRemainingOriginalAndResumesAfterReturning() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val dao = app.database.downloadDao()
        val nonce = UUID.randomUUID().toString()
        val key = "PTT_BEAUTY:$nonce"
        val manager = androidx.work.WorkManager.getInstance(app)
        val activity = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 25_000
            val url = "https://127.0.0.1:${server.localPort}/$nonce"
            val task =
                DownloadTaskEntity(key, "PTT_BEAUTY", "Beauty", nonce, "Interrupted", url, null, 2, 0, "QUEUED", 1, 1)
            val items = (0..1).map {
                DownloadItemEntity("$key:$it", key, "$it", it, "$url/$it", "NONE", false, status = "QUEUED")
            }
            try {
                dao.saveArchive(task, items)
                app.vaultStorage.writeMediaAtomically(
                    SiteId.PTT_BEAUTY,
                    nonce,
                    0,
                    "0",
                    "jpg",
                    byteArrayOf(1).inputStream(),
                )
                activity.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                app.postDownloadManager.resumePending()
                server.accept().use {
                    assertEquals(1, dao.getTask(key)?.completedCount)
                    manager.cancelUniqueWork("kura_dl_$key").result.get()
                    withTimeout(5_000) { dao.observeTask(key).first { it?.status == "QUEUED" } }
                }
                app.vaultStorage.writeMediaAtomically(
                    SiteId.PTT_BEAUTY,
                    nonce,
                    1,
                    "1",
                    "jpg",
                    byteArrayOf(2).inputStream(),
                )
                activity.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                val done = withTimeout(20_000) { dao.observeTask(key).first { it?.status == "COMPLETED" } }
                assertEquals(2, done?.completedCount)
            } finally {
                activity.close()
                app.postDownloadManager.deleteArchivedPost(key)
            }
        }
        Unit
    }

    @Test
    fun unavailableArticleRetainsReasonBeforeAnyImageExists() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val id = UUID.randomUUID().toString()
        val summary = com.vdustr.kura.core.model.PostSummary(
            id,
            SiteId.PTT_BEAUTY,
            "Beauty",
            "Unavailable article",
            "",
            "https://127.0.0.1:1/$id",
        )
        val key = "PTT_BEAUTY:$id"
        try {
            app.postDownloadManager.requestArchive(summary)
            val task = withTimeout(30_000) {
                app.database.downloadDao().observeTask(key).first { it?.status == "FAILED" }
            }
            assertEquals(0, task?.totalCount)
            assertTrue(!task?.failureReason.isNullOrBlank())
        } finally {
            app.postDownloadManager.deleteArchivedPost(key)
        }
        Unit
    }

    @Test
    fun failedWorkerDoesNotStrandTheNextAlbumOrStayDownloading() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val dao = app.database.downloadDao()
        val nonce = UUID.randomUUID().toString()
        val url = "https://example.invalid/$nonce"
        // An unreadable saved source forces an exception outside the per-image transfer handler.
        val bad = DownloadTaskEntity(
            "unknown:$nonce", "unknown", "all", nonce, "Unreadable", url, null, 1, 0, "DOWNLOADING", 1, 1,
        )
        val good = bad.copy(postKey = "PTT_BEAUTY:$nonce", siteId = "PTT_BEAUTY", status = "QUEUED")
        try {
            dao.upsertTask(bad)
            dao.saveArchive(
                good,
                listOf(
                    DownloadItemEntity(
                        "${good.postKey}:1",
                        good.postKey,
                        "1",
                        0,
                        url,
                        "NONE",
                        status = "QUEUED",
                    ),
                ),
            )
            app.vaultStorage.writeMediaAtomically(SiteId.PTT_BEAUTY, nonce, 0, "1", "jpg", byteArrayOf(1).inputStream())
            app.postDownloadManager.resumePending()
            withTimeout(20_000) { dao.observeTask(good.postKey).first { it?.status == "COMPLETED" } }
            val failed = withTimeout(180_000) { dao.observeTask(bad.postKey).first { it?.status == "FAILED" } }
            assertTrue(!failed?.failureReason.isNullOrBlank())
        } finally {
            app.postDownloadManager.deleteArchivedPost(bad.postKey)
            app.postDownloadManager.deleteArchivedPost(good.postKey)
        }
        Unit
    }

    @Test
    fun viewingAnOriginalPromotesItOnlyForActiveArchivesAndRecoveryDrainsTheQueue() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val dao = app.database.downloadDao()
        val nonce = UUID.randomUUID().toString()
        val url = "https://example.invalid/$nonce.png"
        val cache = requireNotNull(app.imageLoader.diskCache)
        val editor = withTimeout(4_000) {
            var available = cache.openEditor(url)
            while (available == null) {
                kotlinx.coroutines.delay(25)
                available = cache.openEditor(url)
            }
            available
        }
        cache.fileSystem.write(editor.data) {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, outputStream())
        }
        editor.commit()
        val tasks = listOf("QUEUED", "QUEUED", "PAUSED").mapIndexed { i, status ->
            val id = "$nonce-$i"
            val key = "PTT_BEAUTY:$id"
            val task = DownloadTaskEntity(key, "PTT_BEAUTY", "Beauty", id, "Sample", url, null, 2, 0, status, 1, 1)
            val items = (0..1).map {
                DownloadItemEntity(
                    "$key:$it",
                    key,
                    "$it",
                    it,
                    if (it == 0) url else "$url?next",
                    "NONE",
                    true,
                    status = "QUEUED",
                )
            }
            dao.saveArchive(task, items)
            app.vaultStorage.writeMediaAtomically(SiteId.PTT_BEAUTY, id, 1, "1", "png", byteArrayOf(1).inputStream())
            task
        }
        try {
            val request = ImageRequest.Builder(
                app,
            ).data(BrowserImageRequest(url, url)).diskCacheKey(url).size(2).build()
            assertTrue(app.imageLoader.execute(request) is SuccessResult)
            for (task in tasks.take(2)) {
                withTimeout(4_000) { dao.observeTask(task.postKey).first { it?.completedCount == 1 } }
                assertNotNull(app.vaultStorage.findLocalMediaFile(SiteId.PTT_BEAUTY, task.postId, "0"))
            }
            app.postDownloadManager.resumePending()
            for (task in tasks.take(2)) {
                withTimeout(20_000) { dao.observeTask(task.postKey).first { it?.status == "COMPLETED" } }
                assertEquals(2, dao.getTask(task.postKey)?.completedCount)
            }
            assertEquals(tasks.last(), dao.getTask(tasks.last().postKey))
        } finally {
            for (task in tasks) app.postDownloadManager.deleteArchivedPost(task.postKey)
            cache.remove(url)
        }
    }
}
