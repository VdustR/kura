package com.vdustr.kura

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.fetch.SourceFetchResult
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.toUri
import com.vdustr.kura.core.database.DownloadItemEntity
import com.vdustr.kura.core.database.DownloadTaskEntity
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.download.DownloadDependenciesProvider
import com.vdustr.kura.core.download.PostDownloadManager
import com.vdustr.kura.core.download.VaultStorage
import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.AndroidWebViewBrowserFetcher
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.network.RefererPolicyInterceptor
import com.vdustr.kura.core.prefetch.AndroidNetworkPolicyChecker
import com.vdustr.kura.core.prefetch.CoilMediaPrefetchTarget
import com.vdustr.kura.core.prefetch.NetworkPrefetchMode
import com.vdustr.kura.core.prefetch.SmartPrefetcher
import com.vdustr.kura.feature.feed.resolveOrderedSites
import com.vdustr.kura.source.api.RequestPriority
import com.vdustr.kura.source.api.RetryAfterCooldown
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceRegistry
import com.vdustr.kura.source.api.SourceResult
import com.vdustr.kura.source.dcard.AndroidWebViewJsonFetcher
import com.vdustr.kura.source.ptt.PttBeautySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

class KuraApplication :
    Application(),
    SingletonImageLoader.Factory,
    DownloadDependenciesProvider,
    com.vdustr.kura.core.network.BrowserPreferenceOwner {

    internal val generation by lazy {
        getSharedPreferences("library", MODE_PRIVATE).getString("generation", "").orEmpty()
    }
    internal fun storeName(base: String, id: String = generation) = if (id.isEmpty()) base else "$base-$id"
    internal fun vaultDir(id: String = generation) = filesDir.resolve(storeName("vault", id))
    override val browserPreferenceName get() = storeName("browser")

    internal val prefs by lazy {
        getSharedPreferences(storeName("kura_prefs"), MODE_PRIVATE)
    }

    val networkPolicy by lazy { AndroidNetworkPolicyChecker(this) }
    val cacheLimitMiB get() = prefs.getInt("image_cache_mib", 512)
    val prefetchMode get() = NetworkPrefetchMode.entries.firstOrNull {
        it.name == prefs.getString("prefetch_mode", null)
    } ?: NetworkPrefetchMode.ALWAYS

    private val viewedOriginals = Channel<String>(Channel.BUFFERED)
    private val cacheLimits = Channel<Int>(Channel.CONFLATED)
    private val imageCache by lazy {
        AdjustableImageCache(cacheDir.resolve("kura_image_cache").toOkioPath(), cacheLimitMiB * 1024L * 1024)
    }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (url in viewedOriginals) {
                try {
                    database.downloadDao().outstandingForOriginal(url).forEach { promoteCachedItem(it) }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // The durable worker still owns recovery if this opportunistic copy fails.
                    android.util.Log.w("KuraArchive", "Could not promote a viewed original", failure)
                }
            }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (limit in cacheLimits) imageCache.enforceLimit(limit * 1024L * 1024)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            postDownloadManager.resumePending()
            val library = getSharedPreferences("library", MODE_PRIVATE)
            val previous = library.getString("previous", null)
            if (previous != null && previous != generation && generation == library.getString("generation", null)) {
                if (vaultDir(previous).deleteRecursively()) {
                    deleteDatabase(storeName("kura.db", previous))
                    deleteSharedPreferences(storeName("kura_prefs", previous))
                    deleteSharedPreferences(storeName("browser", previous))
                    library.edit().remove("previous").apply()
                }
            }
        }
        cacheLimits.trySend(cacheLimitMiB)
    }

    fun setCacheLimit(limit: Int) {
        require(limit in listOf(256, 512, 1024))
        prefs.edit().putInt("image_cache_mib", limit).apply()
        cacheLimits.trySend(limit)
    }

    fun setPrefetchMode(mode: NetworkPrefetchMode) {
        prefs.edit().putString("prefetch_mode", mode.name).apply()
        smartPrefetcher.config = smartPrefetcher.config.copy(mode = mode)
        if (!networkPolicy.shouldPrefetch(mode)) smartPrefetcher.cancelAll()
    }

    var pttMinPushCount: Int
        get() = prefs.getInt("ptt_min_push_count", PttBeautySource.DEFAULT_MIN_PUSH_COUNT)
        set(value) {
            prefs.edit().putInt("ptt_min_push_count", value.coerceIn(0, 100)).apply()
        }

    var viewerReverseHorizontal: Boolean
        get() = prefs.getBoolean("viewer_reverse_horizontal", false)
        set(value) {
            prefs.edit().putBoolean("viewer_reverse_horizontal", value).apply()
        }

    var hiddenSites: Set<SiteId>
        get() {
            val saved = prefs.getStringSet("hidden_sites", emptySet()).orEmpty()
            val enabledOptionalSites = prefs.getStringSet("enabled_optional_sites", null)
                ?: prefs.getStringSet("enabled_v2ph_directories", emptySet()).orEmpty()
            return resolveHiddenSites(customSiteOrder, saved, enabledOptionalSites)
        }
        set(value) {
            require(customSiteOrder.any { it !in value })
            prefs.edit()
                .putStringSet("hidden_sites", value.filter { !it.hiddenByDefault }.map { it.name }.toSet())
                .putStringSet(
                    "enabled_optional_sites",
                    customSiteOrder.filter {
                        it.hiddenByDefault &&
                            it !in value
                    }.map { it.name }.toSet(),
                )
                .apply()
        }

    var customSiteOrder: List<SiteId>
        get() {
            val saved = prefs.getString("site_order", null)
                ?.split(',')
                ?.filter { it.isNotBlank() }
                .orEmpty()
            return resolveOrderedSites(
                savedNames = saved,
                defaultOrder = sourceRegistry.orderedSiteIds.toList(),
            )
        }
        set(value) {
            prefs.edit().putString("site_order", value.joinToString(",") { it.name }).apply()
        }

    val okHttpClient: OkHttpClient by lazy {
        KuraHttpClientFactory.create(context = this)
    }

    val mediaResolver by lazy {
        DefaultMediaResolver()
    }

    override val database: KuraDatabase by lazy {
        KuraDatabase.build(this, storeName("kura.db"))
    }

    override val vaultStorage: VaultStorage by lazy {
        VaultStorage(vaultDir()).apply { ensureNoMedia() }
    }

    val postDownloadManager: PostDownloadManager by lazy {
        PostDownloadManager(this, database, vaultStorage)
    }

    private val dcardCooldown by lazy { com.vdustr.kura.core.network.DcardCooldown.from(this) }

    val webViewBrowserFetcher: AndroidWebViewBrowserFetcher by lazy {
        AndroidWebViewBrowserFetcher(this, dcardCooldown)
    }

    val sourceRegistry: SourceRegistry by lazy {
        val jkfPrefs = getSharedPreferences("jkf_requests", MODE_PRIVATE)
        createSourceRegistry(
            jkfBoardCooldown = RetryAfterCooldown(
                "JKF",
                initialDeadline = jkfPrefs.getLong("retry_at", 0),
                saveDeadline = { jkfPrefs.edit().putLong("retry_at", it).apply() },
            ),
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
            webViewBrowserFetcher = webViewBrowserFetcher,
            jsonFetcher = AndroidWebViewJsonFetcher(this, dcardCooldown),
            diskStore = FilePostDetailDiskStore(cacheDir),
            minPushCount = { pttMinPushCount },
        )
    }

    val siteSources: Map<SiteId, SiteSource>
        get() = sourceRegistry.byId

    private val transfers = com.vdustr.kura.core.download.SiteTransferQueue()

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(this)
            .components {
                add(
                    Interceptor { chain ->
                        val source = chain.request.transferOrigin()
                        val result = if (source == null) chain.proceed() else transfers.run(source) { chain.proceed() }
                        val url = chain.request.diskCacheKey
                        if (url != null && result is coil3.request.SuccessResult) {
                            viewedOriginals.send(url)
                        }
                        result
                    },
                )
                add(WebViewCoilFetcherFactory(webViewBrowserFetcher))
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(this, 0.22)
                    .build()
            }
            .diskCache { imageCache }
            .build()
    }

    val smartPrefetcher: SmartPrefetcher by lazy {
        SmartPrefetcher(
            mediaTarget = CoilMediaPrefetchTarget(this, imageLoader),
            policyChecker = networkPolicy,
            initialConfig = com.vdustr.kura.core.prefetch.PrefetchConfig(mode = prefetchMode),
            vaultLocator = vaultStorage,
        )
    }

    override suspend fun prepareArchive(task: DownloadTaskEntity): String? {
        val site = SiteId.valueOf(task.siteId)
        val summary = com.vdustr.kura.core.model.PostSummary(
            task.postId,
            site,
            task.boardKey,
            task.title,
            "",
            task.sourceUrl,
            task.coverUrl,
            coverFetchViaBrowser = task.coverFetchViaBrowser == true,
        )
        val result = com.vdustr.kura.source.api.loadWithin(90_000L) {
            siteSources.getValue(site).fetchPostDetail(summary)
        }
        return when (result) {
            is SourceResult.Failure -> when (val error = result.error) {
                FetchFailure.WebViewUnavailable -> FetchFailure.WebViewUnavailable.MESSAGE
                is FetchFailure.VerificationRequired -> error.reason
                is FetchFailure.HttpError -> "HTTP ${error.statusCode} · ${error.message}"
                is FetchFailure.NetworkError -> error.message
                is FetchFailure.ParseError -> error.message
            }
            is SourceResult.Success -> if (result.data.mediaItems.isEmpty()) {
                "這篇文章沒有可封存的圖片"
            } else {
                postDownloadManager.prepareIfActive(result.data)
                null
            }
        }
    }

    suspend fun useReaderDetailForArchive(detail: com.vdustr.kura.core.model.PostDetail) = withContext(Dispatchers.IO) {
        postDownloadManager.prepareIfActive(detail)
        val key = PostDownloadManager.postKey(detail.summary.siteId, detail.summary.id)
        for (item in database.downloadDao().getItemsForTask(key)) {
            if (item.status != "COMPLETED") {
                try {
                    promoteCachedItem(item)
                } catch (failure: IOException) {
                    android.util.Log.w("KuraArchive", "Could not copy cached original", failure)
                }
            }
        }
    }

    override suspend fun archiveMedia(task: DownloadTaskEntity, item: DownloadItemEntity): File =
        withOriginal(task.sourceUrl, item.url, item.refererPolicy, item.fetchViaBrowser) { input, mime ->
            writeOriginal(task, item, input, mime)
        }

    override suspend fun promoteCachedItem(item: DownloadItemEntity) {
        postDownloadManager.promoteIfPending(item) { task ->
            val site = SiteId.valueOf(task.siteId)
            vaultStorage.findLocalMediaFile(
                site,
                task.postId,
                item.mediaId,
            ) ?: imageCache.openSnapshot(item.url)?.use { snapshot ->
                imageCache.fileSystem.read(snapshot.data) { writeOriginal(task, item, inputStream(), null) }
            }
        }
    }

    private fun writeOriginal(
        task: DownloadTaskEntity,
        item: DownloadItemEntity,
        input: java.io.InputStream,
        mime: String?,
    ): File {
        val extension = when (mime?.substringBefore(';')?.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "video/mp4" -> "mp4"
            else -> android.net.Uri.parse(item.url).lastPathSegment
                ?.substringAfterLast('.')?.lowercase()
                ?.takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "mp4", "avif") } ?: "jpg"
        }
        return vaultStorage.writeMediaAtomically(
            SiteId.valueOf(task.siteId),
            task.postId,
            item.itemIndex,
            item.mediaId,
            extension,
            input,
        )
    }

    suspend fun copyOriginal(
        summary: com.vdustr.kura.core.model.PostSummary,
        item: com.vdustr.kura.core.model.MediaItem,
        out: java.io.OutputStream,
    ) {
        val local = vaultStorage.findLocalMediaFile(summary.siteId, summary.id, item.id)
        if (local != null) {
            withContext(Dispatchers.IO) { local.inputStream().use { it.copyTo(out) } }
        } else {
            withContext(RequestPriority.Background) {
                withOriginal(summary.url, item.url, item.refererPolicy.name, item.fetchViaBrowser) { stream, _ ->
                    stream.copyTo(out)
                }
            }
        }
    }

    suspend fun warmOriginal(
        summary: com.vdustr.kura.core.model.PostSummary,
        item: com.vdustr.kura.core.model.MediaItem,
    ) {
        if (vaultStorage.findLocalMediaFile(summary.siteId, summary.id, item.id) != null) return
        withOriginal(summary.url, item.url, item.refererPolicy.name, item.fetchViaBrowser, onCached = {
            Unit
        }) { input, _ ->
            val disk = requireNotNull(imageLoader.diskCache)
            if (disk.openSnapshot(item.url)?.use { true } != true) {
                val editor = disk.openEditor(item.url) ?: throw IOException("快取無法寫入")
                try {
                    disk.fileSystem.write(editor.data) { input.copyTo(outputStream()) }
                    editor.commit()
                } catch (failure: Exception) {
                    editor.abort()
                    throw failure
                }
            }
        }
    }

    private suspend fun <T> withOriginal(
        sourceUrl: String,
        url: String,
        policy: String,
        browserMode: Boolean?,
        onCached: (() -> T)? = null,
        save: (java.io.InputStream, String?) -> T,
    ): T = withContext(Dispatchers.IO) {
        transfers.run(sourceUrl) {
            val disk = imageLoader.diskCache
            disk?.openSnapshot(url)?.use { snapshot ->
                if (onCached != null) return@run onCached()
                return@run disk.fileSystem.read(snapshot.data) { save(inputStream(), null) }
            }
            val uri = android.net.Uri.parse(sourceUrl)
            val headers = NetworkHeaders.Builder()
                .set(RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN, "${uri.scheme}://${uri.authority}/")
                .set(RefererPolicyInterceptor.HEADER_REFERER_POLICY, policy).build()
            val request = ImageRequest.Builder(this@KuraApplication).data(url).httpHeaders(headers).build()
            val options = Options(context = this@KuraApplication, diskCacheKey = url, extras = request.extras)
            suspend fun fetch(browser: Boolean): SourceFetchResult {
                val data = if (browser) BrowserImageRequest(url, sourceUrl) else url.toUri()
                val fetcher = imageLoader.components.newFetcher(data, options, imageLoader)?.first
                return fetcher?.fetch() as? SourceFetchResult
                    ?: throw IOException("No media source")
            }
            val result = try {
                fetch(browserMode == true)
            } catch (failure: IOException) {
                if (browserMode != null) throw failure
                fetch(true)
            }
            result.source.use { image ->
                val cachedFile = image.fileOrNull()
                if (onCached != null && cachedFile != null && cachedFile.parent == disk?.directory) {
                    return@run onCached()
                }
                save(image.source().inputStream(), result.mimeType)
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader
}

private fun ImageRequest.transferOrigin(): String? {
    val origin = httpHeaders[RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN]
    val model = data
    if (model is BrowserImageRequest) return model.refererUrl ?: origin ?: model.url
    if (model is File) return null
    val url = model.toString()
    if (url.startsWith("file:") || url.startsWith("content:")) return null
    return origin ?: url.takeIf { it.startsWith("https://") || it.startsWith("http://") }
}

internal fun resolveHiddenSites(
    order: List<SiteId>,
    hiddenNames: Set<String>,
    enabledOptionalSites: Set<String>,
): Set<SiteId> {
    val hidden = order.filterTo(mutableSetOf()) {
        if (it.hiddenByDefault) it.name !in enabledOptionalSites else it.name in hiddenNames
    }
    if (hidden.size == order.size) order.firstOrNull()?.let(hidden::remove)
    return hidden
}
