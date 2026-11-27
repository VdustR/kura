package com.vdustr.kura.core.download

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object VaultExporter {

    suspend fun exportToZip(contentResolver: ContentResolver, targetUri: Uri, files: List<File>) =
        withContext(Dispatchers.IO) {
            contentResolver.openOutputStream(targetUri)?.use { out ->
                writeZip(out, files)
            } ?: error("Unable to open output stream for $targetUri")
        }

    fun writeZip(outputStream: OutputStream, files: List<File>) {
        ZipOutputStream(outputStream).use { zip ->
            files.forEachIndexed { index, file ->
                if (!file.exists() || !file.isFile) return@forEachIndexed
                val ext = file.extension.ifEmpty { "jpg" }
                val entryName = "${(index + 1).toString().padStart(3, '0')}_${file.nameWithoutExtension}.$ext"
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { input ->
                    input.copyTo(zip)
                }
                zip.closeEntry()
            }
        }
    }

    suspend fun exportToMediaStore(contentResolver: ContentResolver, files: List<File>, albumName: String): Int =
        withContext(Dispatchers.IO) {
            val safeAlbum = albumName.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fff._-]"), "_").take(48)
            var exported = 0
            for (file in files) {
                if (!file.exists() || !file.isFile) continue
                val mime = when (file.extension.lowercase()) {
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    "gif" -> "image/gif"
                    else -> "image/jpeg"
                }
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/Kura/$safeAlbum",
                    )
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: continue
                contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                exported++
            }
            exported
        }
}
