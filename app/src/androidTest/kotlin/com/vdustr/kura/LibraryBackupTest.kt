package com.vdustr.kura

import androidx.test.platform.app.InstrumentationRegistry
import com.vdustr.kura.core.database.BookmarkEntity
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.database.ExcludedImageEntity
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.database.ReadHistoryEntity
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class LibraryBackupTest {
    @Test
    fun roundTripAndRejectDamagedArchive() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val post = "PTT_BEAUTY:backup-test"
        val url = "https://www.ptt.cc/bbs/Beauty/test.html"
        val image = byteArrayOf(4, 8, 15, 16, 23, 42)
        val bookmark = BookmarkEntity(post, "PTT_BEAUTY", "Beauty", "backup-test", "Sample", url, null, 11)
        val history = ReadHistoryEntity(post, "PTT_BEAUTY", "Beauty", "backup-test", "Sample", 0, 12)
        val task = DownloadTaskEntity(
            post, "PTT_BEAUTY", "Beauty", "backup-test", "Sample", url, null, 1, 1, "COMPLETED", 13, 14,
        )
        val item = DownloadItemEntity(
            "$post:one", post, "one", 0,
            "https://example.org/one.jpg",
            "NONE", null, "one.jpg", "COMPLETED",
        )
        app.vaultStorage.writeMediaAtomically(SiteId.PTT_BEAUTY, "backup-test", 0, "one", "jpg", image.inputStream())
        app.database.bookmarkDao().upsert(bookmark)
        app.database.readHistoryDao().upsert(history)
        app.database.downloadDao().saveArchive(task, listOf(item))
        app.database.downloadDao().excludeImages(
            listOf(ExcludedImageEntity(post, item.url)),
        )
        val paused = task.copy(postKey = "PTT_BEAUTY:paused", postId = "paused", status = "PAUSED", completedCount = 0)
        app.database.downloadDao().upsertTask(paused)
        val bytes = ByteArrayOutputStream().apply { LibraryBackup.export(app, this) }.toByteArray()
        val corrupt = ByteArrayOutputStream()
        ZipOutputStream(corrupt).use { zip ->
            ZipInputStream(bytes.inputStream()).use { source ->
                while (true) {
                    val entry = source.nextEntry ?: break
                    zip.putNextEntry(ZipEntry(entry.name))
                    if (entry.name.endsWith("/one.jpg")) zip.write(0) else source.copyTo(zip)
                    zip.closeEntry()
                }
            }
        }
        val pointer = app.getSharedPreferences("library", 0)
        val initial = pointer.getString("generation", "")
        assertTrue(
            runCatching {
                LibraryBackup.restore(app, corrupt.toByteArray().inputStream()) { _, _ ->
                    error("Damaged input reached confirmation")
                }
            }.isFailure,
        )
        assertEquals(initial, pointer.getString("generation", ""))
        assertTrue(!LibraryBackup.restore(app, bytes.inputStream()) { _, _ -> false })
        assertEquals(initial, pointer.getString("generation", ""))
        LibraryBackup.restore(app, bytes.inputStream()) { data, size ->
            assertEquals("FAILED", data.tasks.single { it.postKey == paused.postKey }.status)
            assertTrue(paused.postKey in data.pausedTasks)
            assertTrue(task in data.tasks)
            assertTrue(size >= image.size)
            true
        }
        val restoredId = requireNotNull(pointer.getString("generation", null))
        assertNotEquals(initial, restoredId)
        val db = KuraDatabase.build(app, app.storeName("kura.db", restoredId))
        try {
            assertEquals(task, db.downloadDao().getTask(post))
            assertEquals(paused, db.downloadDao().getTask(paused.postKey))
            assertEquals(listOf(item), db.downloadDao().getItemsForTask(post))
            assertEquals(listOf(item.url), db.downloadDao().observeExcludedImages(post).first())
            assertTrue(bookmark in db.bookmarkDao().observeAll().first())
            assertTrue(history in db.readHistoryDao().observeRecent().first())
            assertArrayEquals(image, app.vaultDir(restoredId).resolve("PTT_BEAUTY/backup-test/one.jpg").readBytes())
            assertEquals(
                app.cacheLimitMiB,
                app.getSharedPreferences(app.storeName("kura_prefs", restoredId), 0).getInt("image_cache_mib", 0),
            )
        } finally {
            db.close()
        }
    }
}
