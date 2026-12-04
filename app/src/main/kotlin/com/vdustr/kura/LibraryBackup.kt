package com.vdustr.kura

import androidx.room.withTransaction
import com.vdustr.kura.core.database.BookmarkEntity
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.database.ExcludedImageEntity
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.database.ReadHistoryEntity
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.prefetch.NetworkPrefetchMode
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
internal data class BackupSettings(
    val cacheMiB: Int,
    val prefetch: String,
    val pttMin: Int,
    val reverse: Boolean,
    val order: List<String>,
    val hidden: Set<String>,
    val userAgent: String,
)

@Serializable
internal data class LibraryManifest(
    val format: String,
    val version: Int,
    val settings: BackupSettings,
    val bookmarks: List<BookmarkEntity>,
    val history: List<ReadHistoryEntity>,
    val tasks: List<DownloadTaskEntity>,
    val items: List<DownloadItemEntity>,
    val files: Map<String, String>,
    val pausedTasks: Set<String> = emptySet(),
    val pendingDetails: Set<String> = emptySet(),
    val excludedImages: List<ExcludedImageEntity> = emptyList(),
)

internal object LibraryBackup {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MANIFEST_NAME = "manifest.json"
    private const val MANIFEST_LIMIT = 32 * 1024 * 1024

    suspend fun export(app: KuraApplication, output: OutputStream) {
        val hashes = mutableMapOf<String, String>()
        val db = app.database
        val snapshot = db.withTransaction {
            val dao = db.downloadDao()
            val tasks = dao.observeAllTasks().first()
            LibraryManifest(
                "kura-library",
                1,
                BackupSettings(
                    app.cacheLimitMiB,
                    app.prefetchMode.name,
                    app.pttMinPushCount,
                    app.viewerReverseHorizontal,
                    app.customSiteOrder.map { it.name },
                    app.hiddenSites.map { it.name }.toSet(),
                    KuraHttpClientFactory.customUserAgent(app),
                ),
                db.bookmarkDao().observeAll().first(),
                db.readHistoryDao().observeRecent(Int.MAX_VALUE).first(),
                tasks.map { task ->
                    // Older v1 readers can retain partial files without starting unsupported work.
                    if (task.status == "PAUSED" || (task.totalCount == 0 && task.status == "QUEUED")) {
                        task.copy(status = if (task.completedCount > 0) "PARTIAL_FAILED" else "FAILED")
                    } else {
                        task
                    }
                },
                tasks.flatMap { dao.getItemsForTask(it.postKey) },
                hashes,
                tasks.filter { it.status == "PAUSED" }.map { it.postKey }.toSet(),
                tasks.filter { it.status == "QUEUED" && it.totalCount == 0 }.map { it.postKey }.toSet(),
                dao.allExcludedImages(),
            )
        }
        ZipOutputStream(output.buffered()).use { zip ->
            val files = app.vaultDir().walkTopDown().filter {
                it.isFile && it.name != ".nomedia" && !it.name.endsWith(".tmp")
            }
            for (file in files) {
                val path = file.relativeTo(app.vaultDir()).invariantSeparatorsPath
                validatePath(path)
                zip.putNextEntry(ZipEntry("vault/$path"))
                hashes[path] = file.inputStream().use { copyAndHash(it, zip) }
                zip.closeEntry()
            }
            validate(snapshot)
            val metadata = json.encodeToString(LibraryManifest.serializer(), snapshot).toByteArray()
            require(metadata.size <= MANIFEST_LIMIT)
            zip.putNextEntry(ZipEntry(MANIFEST_NAME))
            zip.write(metadata)
            zip.closeEntry()
        }
    }

    suspend fun restore(
        app: KuraApplication,
        input: InputStream,
        confirm: suspend (LibraryManifest, Long) -> Boolean,
    ): Boolean {
        val id = UUID.randomUUID().toString()
        val root = app.vaultDir(id)
        check(root.mkdir())
        val databaseName = app.storeName("kura.db", id)
        val prefsName = app.storeName("kura_prefs", id)
        val browserName = app.storeName("browser", id)
        var activated = false
        try {
            val hashes = mutableMapOf<String, String>()
            var totalBytes = 0L
            var manifest: LibraryManifest? = null
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == MANIFEST_NAME) {
                        require(manifest == null)
                        val bytes = java.io.ByteArrayOutputStream()
                        copyBounded(zip, bytes, MANIFEST_LIMIT.toLong())
                        manifest = json.decodeFromString<LibraryManifest>(bytes.toString("UTF-8"))
                    } else {
                        require(entry.name.startsWith("vault/"))
                        val path = entry.name.removePrefix("vault/")
                        validatePath(path)
                        require(path !in hashes && hashes.size < 500_000)
                        val file = root.resolve(path)
                        file.parentFile!!.mkdirs()
                        val available = root.usableSpace - 32L * 1024 * 1024
                        hashes[path] = file.outputStream().use { copyAndHash(zip, it, available) }
                    }
                    if (entry.name !=
                        MANIFEST_NAME
                    ) {
                        totalBytes += root.resolve(entry.name.removePrefix("vault/")).length()
                    }
                    zip.closeEntry()
                }
            }
            val data = requireNotNull(manifest)
            validate(data)
            require(data.files == hashes) { "封存檔案不完整或校驗失敗" }
            if (!confirm(data, totalBytes)) return false
            val db = KuraDatabase.build(app, databaseName)
            try {
                db.withTransaction {
                    data.bookmarks.forEach { db.bookmarkDao().upsert(it) }
                    data.history.forEach { db.readHistoryDao().upsert(it) }
                    data.tasks.forEach { task ->
                        val status = when (task.postKey) {
                            in data.pausedTasks -> "PAUSED"
                            in data.pendingDetails -> "QUEUED"
                            else -> task.status
                        }
                        db.downloadDao().upsertTask(task.copy(status = status))
                    }
                    db.downloadDao().upsertItems(data.items)
                    db.downloadDao().excludeImages(data.excludedImages)
                }
            } finally {
                db.close()
            }
            val settings = data.settings
            val enabledOptionalSites = SiteId.entries.filter {
                it.hiddenByDefault &&
                    it.name in settings.order &&
                    it.name !in settings.hidden
            }
                .map { it.name }.toSet()
            val editor = app.getSharedPreferences(prefsName, 0).edit()
            editor.putInt("image_cache_mib", settings.cacheMiB)
            editor.putString("prefetch_mode", settings.prefetch)
            editor.putInt("ptt_min_push_count", settings.pttMin)
            editor.putBoolean("viewer_reverse_horizontal", settings.reverse)
            editor.putString("site_order", settings.order.joinToString(","))
            editor.putStringSet("hidden_sites", settings.hidden)
            editor.putStringSet("enabled_optional_sites", enabledOptionalSites)
            check(editor.commit())
            val browser = app.getSharedPreferences(browserName, 0).edit()
            check(browser.putString("userAgent", settings.userAgent).commit())
            activated = app.getSharedPreferences("library", 0).edit()
                .putString("previous", app.generation).putString("generation", id).commit()
            check(activated)
            return true
        } finally {
            if (!activated) {
                root.deleteRecursively()
                app.deleteDatabase(databaseName)
                app.deleteSharedPreferences(prefsName)
                app.deleteSharedPreferences(browserName)
            }
        }
    }

    private fun validatePath(path: String) {
        val parts = path.split('/')
        require(parts.size == 3 && parts.all { it.matches(Regex("[A-Za-z0-9._-]+")) && it != "." && it != ".." })
        SiteId.valueOf(parts.first())
    }

    private fun validate(data: LibraryManifest) {
        require(data.format == "kura-library" && data.version == 1) { "不支援此備份格式或版本" }
        require(data.excludedImages.distinct().size == data.excludedImages.size)
        for (image in data.excludedImages) {
            SiteId.valueOf(image.postKey.substringBefore(':'))
            require(image.postKey.substringAfter(':', "").isNotBlank() && image.url.isNotBlank())
        }
        val settings = data.settings
        require(settings.cacheMiB in listOf(256, 512, 1024) && settings.pttMin in 0..100)
        NetworkPrefetchMode.valueOf(settings.prefetch)
        require(KuraHttpClientFactory.validUserAgent(settings.userAgent))
        val tasks = data.tasks.associateBy { it.postKey }
        require(data.pausedTasks.all { tasks[it]?.status in setOf("FAILED", "PARTIAL_FAILED") })
        for (key in data.pendingDetails) {
            val task = requireNotNull(tasks[key])
            require(task.totalCount == 0 && task.status == "FAILED" && key !in data.pausedTasks)
        }
        require(tasks.size == data.tasks.size && data.items.distinctBy { it.itemKey }.size == data.items.size)
        require(data.bookmarks.distinctBy { it.postKey }.size == data.bookmarks.size)
        require(data.history.distinctBy { it.postKey }.size == data.history.size)
        for (task in data.tasks) {
            SiteId.valueOf(task.siteId)
            DownloadStatus.valueOf(task.status)
            require(task.postKey == "${task.siteId}:${task.postId}" && task.postId !in listOf("", ".", ".."))
            requireWebUrl(task.sourceUrl)
        }
        for (item in data.items) {
            val task = requireNotNull(tasks[item.postKey])
            require(item.itemKey == "${task.postKey}:${item.mediaId}")
            requireWebUrl(item.url)
            require(item.mediaId !in listOf("", ".", ".."))
            if (item.status == DownloadStatus.COMPLETED.name) {
                val dir = task.postId.replace(Regex("[^A-Za-z0-9._-]"), "_")
                require("${task.siteId}/$dir/${item.localFileName}" in data.files) { "備份缺少已封存的圖片" }
            }
        }
    }

    private fun requireWebUrl(value: String) {
        val uri = java.net.URI(value)
        require(uri.scheme in listOf("http", "https") && uri.host != null && uri.userInfo == null)
    }

    private fun copyAndHash(input: InputStream, output: OutputStream, limit: Long = Long.MAX_VALUE): String {
        val digest = MessageDigest.getInstance("SHA-256")
        copyBounded(DigestInputStream(input, digest), output, limit)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun copyBounded(input: InputStream, output: OutputStream, limit: Long) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            size += read
            require(size <= limit) { "空間不足或備份過大" }
            output.write(buffer, 0, read)
        }
    }
}
