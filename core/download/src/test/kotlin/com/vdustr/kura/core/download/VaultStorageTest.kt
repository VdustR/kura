package com.vdustr.kura.core.download

import com.vdustr.kura.core.model.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

class VaultStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writes media atomically, creates nomedia, and resolves local file`() {
        val root = File(tempFolder.root, "vault")
        val storage = VaultStorage(root)

        val saved = storage.writeMediaAtomically(
            siteId = SiteId.PTT_BEAUTY,
            postId = "M.123.A.456",
            itemIndex = 0,
            mediaId = "M.123.A.456-0",
            extension = "jpg",
            input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
        )

        assertTrue(File(root, ".nomedia").exists())
        assertTrue(saved.exists())

        val found = storage.findLocalMediaFile(SiteId.PTT_BEAUTY, "M.123.A.456", "M.123.A.456-0")
        assertNotNull(found)
        assertEquals(4L, found!!.length())

        storage.deletePost(SiteId.PTT_BEAUTY, "M.123.A.456")
        assertNull(storage.findLocalMediaFile(SiteId.PTT_BEAUTY, "M.123.A.456", "M.123.A.456-0"))
    }

    @Test
    fun `failed replacements preserve the complete file after reopening`() {
        val root = tempFolder.newFolder()
        val site = SiteId.PTT_BEAUTY
        val storage = VaultStorage(root)
        val original = byteArrayOf(1, 2, 3)
        val saved = storage.writeMediaAtomically(site, "post", 0, "image", "jpg", original.inputStream())
        val interrupted = object : InputStream() {
            override fun read(): Int = throw IOException("interrupted")
        }
        for (input in listOf(interrupted, byteArrayOf().inputStream())) {
            assertThrows(IOException::class.java) {
                storage.writeMediaAtomically(site, "post", 0, "image", "jpg", input)
            }
            assertEquals(listOf(saved), saved.parentFile!!.listFiles()!!.toList())
            val reopened = VaultStorage(root).findLocalMediaFile(site, "post", "image")
            assertTrue(original.contentEquals(reopened!!.readBytes()))
        }
    }
}
