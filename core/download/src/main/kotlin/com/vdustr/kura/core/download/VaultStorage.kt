package com.vdustr.kura.core.download

import android.content.Context
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.prefetch.VaultMediaLocator
import java.io.File
import java.io.InputStream

/**
 * Manages app-private L3 Offline Vault storage under `filesDir/vault/<siteId>/<postId>/`
 * with a `.nomedia` marker so archived media never pollutes the device gallery.
 */
class VaultStorage(
    private val vaultRootDir: File,
) : VaultMediaLocator {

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

    fun postDir(siteId: SiteId, postId: String): File {
        return File(File(vaultRootDir, siteId.name), sanitizeSegment(postId))
    }

    override fun findLocalMediaFile(siteId: SiteId, postId: String, mediaId: String): File? {
        val dir = postDir(siteId, postId)
        if (!dir.exists() || !dir.isDirectory) return null
        val prefix = "${sanitizeSegment(mediaId)}."
        return dir.listFiles()?.firstOrNull { file ->
            file.isFile &&
                !file.name.endsWith(".tmp") &&
                file.length() > 0L &&
                (file.name.startsWith(prefix) || file.name == sanitizeSegment(mediaId))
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
        val baseName = "${sanitizeSegment(mediaId)}.$safeExt"
        val tmpFile = File(dir, "$baseName.tmp")
        val targetFile = File(dir, baseName)

        tmpFile.outputStream().use { out ->
            input.copyTo(out)
        }
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tmpFile.renameTo(targetFile)) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }
        return targetFile
    }

    fun listLocalMediaFiles(siteId: SiteId, postId: String): List<File> {
        val dir = postDir(siteId, postId)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") && it.length() > 0L }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    fun deletePost(siteId: SiteId, postId: String): Boolean {
        val dir = postDir(siteId, postId)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    private fun sanitizeSegment(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    }
}
