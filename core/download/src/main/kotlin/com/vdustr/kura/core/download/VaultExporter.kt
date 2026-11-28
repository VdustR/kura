package com.vdustr.kura.core.download

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object VaultExporter {

    suspend fun exportToZip(
        contentResolver: ContentResolver,
        targetUri: Uri,
        files: List<File>,
        progress: (Int, Int) -> Unit = {
                _,
                _,
            ->
        },
    ) = withContext(Dispatchers.IO) {
        contentResolver.openOutputStream(targetUri)?.use { out ->
            writeZip(out, files, progress)
        } ?: error("Unable to open output stream for $targetUri")
    }

    fun writeZip(outputStream: OutputStream, files: List<File>, progress: (Int, Int) -> Unit = { _, _ -> }) {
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
                progress(index + 1, files.size)
            }
        }
    }

    suspend fun exportToDirectory(
        resolver: ContentResolver,
        tree: Uri,
        files: List<File>,
        progress: (Int, Int) -> Unit = {
                _,
                _,
            ->
        },
    ): Int = withContext(Dispatchers.IO) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for ((index, file) in files.withIndex()) {
            val uri = DocumentsContract.createDocument(resolver, parent, mimeType(file), file.name)
                ?: throw IOException("Unable to create an exported file")
            try {
                copyFile(resolver, uri, file)
            } catch (failure: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                    .exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
            progress(index + 1, files.size)
        }
        files.size
    }

    @RequiresApi(29)
    suspend fun exportToMediaStore(
        contentResolver: ContentResolver,
        files: List<File>,
        albumName: String,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        val safeAlbum = albumName.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fff._-]"), "_").take(48)
        for ((index, file) in files.withIndex()) {
            val mime = mimeType(file)
            val collection = if (mime.startsWith("video/")) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val path = "${Environment.DIRECTORY_PICTURES}/Kura/$safeAlbum/"
            val exists = contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "relative_path = ? AND _display_name = ? AND is_pending = 0 AND _size = ?",
                arrayOf(path, file.name, file.length().toString()),
                null,
            )?.use { it.moveToFirst() } == true
            if (exists) {
                progress(index + 1, files.size)
                continue
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, path)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values) ?: throw IOException("Unable to create album item")
            try {
                copyFile(contentResolver, uri, file)
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                if (contentResolver.update(uri, values, null, null) != 1) {
                    throw IOException("Unable to publish album item")
                }
            } catch (failure: Exception) {
                runCatching {
                    contentResolver.delete(uri, null, null)
                }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
            progress(index + 1, files.size)
        }
        files.size
    }

    private fun copyFile(resolver: ContentResolver, uri: Uri, file: File) {
        val stream = resolver.openOutputStream(uri) ?: throw IOException("Unable to open export destination")
        stream.use { output -> file.inputStream().use { input -> input.copyTo(output) } }
    }

    private fun mimeType(file: File): String = when (file.extension.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        else -> "image/jpeg"
    }
}
