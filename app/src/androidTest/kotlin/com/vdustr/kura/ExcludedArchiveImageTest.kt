package com.vdustr.kura

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.database.ExcludedImageEntity
import com.vdustr.kura.core.download.VaultExporter
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.feature.vault.VaultViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

class ExcludedArchiveImageTest {
    @Test
    fun excludingAnImagePreservesItsOriginalAndOmitsItFromSubsequentExports() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val dao = app.database.downloadDao()
        val vault = VaultViewModel(dao, app.postDownloadManager, app.vaultStorage)
        val site = SiteId.PTT_BEAUTY
        val id = UUID.randomUUID().toString()
        val key = "${site.name}:$id"
        val task = DownloadTaskEntity(
            key, site.name, "Beauty", id, "Archive", "https://example.org/post", null, 2, 2, "COMPLETED", 1, 1,
        )
        val original = "https://images.example.org/page-1.png"
        val zip = File.createTempFile("export-", ".cbz", app.cacheDir)
        try {
            val items = (1..2).map { page ->
                val name = "page-$page"
                val file = app.vaultStorage.writeMediaAtomically(
                    site,
                    id,
                    page,
                    name,
                    "png",
                    byteArrayOf(page.toByte()).inputStream(),
                )
                DownloadItemEntity(
                    "$key:$name", key, name, page, "https://images.example.org/$name.png",
                    "NONE", false, file.name, "COMPLETED",
                )
            }
            dao.saveArchive(task, items)
            dao.excludeImages(listOf(ExcludedImageEntity(key, original)))
            val detail = requireNotNull(vault.loadOfflineDetail(task))
            assertEquals(original, detail.mediaItems.first().sourceUrl)
            assertTrue(detail.mediaItems.first().url.startsWith("file:"))
            assertEquals(listOf(original), dao.observeExcludedImages(key).first())
            assertTrue(requireNotNull(vault.cover(task)).endsWith("page-2.png"))
            VaultExporter.exportToZip(app.contentResolver, Uri.fromFile(zip), vault.getLocalFiles(task))
            ZipFile(zip).use { cbz ->
                assertEquals(listOf("001_page-2.png"), cbz.entries().toList().map { it.name })
            }
            assertTrue(app.vaultStorage.findLocalMediaFile(site, id, "page-1")!!.isFile)
            dao.restoreImage(key, original)
            assertEquals(listOf("page-1.png", "page-2.png"), vault.getLocalFiles(task).map { it.name })
        } finally {
            dao.restoreImage(key, original)
            dao.deleteItemsForTask(key)
            dao.deleteTask(key)
            app.vaultStorage.deletePost(site, id)
            zip.delete()
        }
        Unit
    }
}
