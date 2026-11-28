package com.vdustr.kura.core.download

import android.content.Context
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.prefetch.VaultMediaLocator
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Manages app-private L3 Offline Vault storage under `filesDir/vault/<siteId>/<postId>/`
 * with a `.nomedia` marker so archived media never pollutes the device gallery.
 */
class VaultStorage(private val vaultRootDir: File) : VaultMediaLocator {

    constructor(context: Context) : this(File(context.filesDir, "vault"))

    fun ensureNoMedia() {
        if (!vaultRootDir.exists()) {
            vaultRootDir.mkdirs()
        }
        val noMedia = File(vaultRootDir, ".nomedia")
        if (!noMedia.exists()) {
            noMedia.createNewFile()
        }
    }

    fun postDir(siteId: SiteId, postId: String): File = File(File(vaultRootDir, siteId.name), sanitizeSegment(postId))

    override fun findLocalMediaFile(siteId: SiteId, postId: String, mediaId: String): File? {
        val dir = postDir(siteId, postId)
        if (!dir.exists() || !dir.isDirectory) return null
        val safeId = sanitizeSegment(mediaId)
        return dir.listFiles()?.firstOrNull { file ->
            file.isFile &&
                !file.name.endsWith(".tmp") &&
                file.length() > 0L &&
                (file.nameWithoutExtension == safeId || file.name == safeId)
        }
    }

    fun writeMediaAtomically(
        siteId: SiteId,
        postId: String,
        itemIndex: Int,
        mediaId: String,
        extension: String,
        input: InputStream,
    ): File {
        ensureNoMedia()
        val dir = postDir(siteId, postId)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val safeExt = extension.trimStart('.').lowercase().ifEmpty { "jpg" }
        require(safeExt.all { it in 'a'..'z' || it in '0'..'9' })
        val baseName = "${sanitizeSegment(mediaId)}.$safeExt"
        val targetFile = File(dir, baseName)
        val tmpFile = File.createTempFile("media-", ".tmp", dir)
        try {
            val bytesWritten = tmpFile.outputStream().use { input.copyTo(it) }
            if (bytesWritten == 0L) throw IOException("Downloaded media is empty")
            Files.move(
                tmpFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            tmpFile.delete()
        }
        return targetFile
    }

    fun listLocalMediaFiles(siteId: SiteId, postId: String): List<File> {
        val dir = postDir(siteId, postId)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") && it.length() > 0L }
            .orEmpty()
    }

    fun deletePost(siteId: SiteId, postId: String): Boolean {
        val dir = postDir(siteId, postId)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    private fun sanitizeSegment(raw: String): String = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").also {
        require(it.isNotEmpty() && it != "." && it != "..") { "Invalid vault identifier" }
    }
}
