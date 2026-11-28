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
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.AndroidWebViewBrowserFetcher
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.network.RefererPolicyInterceptor
import com.vdustr.kura.core.prefetch.AndroidNetworkPolicyChecker
import com.vdustr.kura.core.prefetch.CoilMediaPrefetchTarget
import com.vdustr.kura.core.prefetch.NetworkPrefetchMode
import com.vdustr.kura.core.prefetch.SmartPrefetcher
import com.vdustr.kura.feature.feed.resolveOrderedSites
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceRegistry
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
    DownloadDependenciesProvider {

    private val prefs by lazy {
        getSharedPreferences("kura_prefs", MODE_PRIVATE)
    }

    val networkPolicy by lazy { AndroidNetworkPolicyChecker(this) }
    val cacheLimitMiB get() = prefs.getInt("image_cache_mib", 512)
    val prefetchMode get() = NetworkPrefetchMode.entries.firstOrNull {
        it.name == prefs.getString("prefetch_mode", null)
    } ?: NetworkPrefetchMode.ALWAYS

    private val cacheLimits = Channel<Int>(Channel.CONFLATED)
    private val imageCache by lazy {
        AdjustableImageCache(cacheDir.resolve("kura_image_cache").toOkioPath(), cacheLimitMiB * 1024L * 1024)
    }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (limit in cacheLimits) imageCache.enforceLimit(limit * 1024L * 1024)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { postDownloadManager.resumePending() }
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
            val enabledDirectories = prefs.getStringSet("enabled_v2ph_directories", emptySet()).orEmpty()
            return resolveHiddenSites(customSiteOrder, saved, enabledDirectories)
        }
        set(value) {
            require(customSiteOrder.any { it !in value })
            prefs.edit()
                .putStringSet("hidden_sites", value.filter { it.v2phDirectory == null }.map { it.name }.toSet())
                .putStringSet(
                    "enabled_v2ph_directories",
                    customSiteOrder.filter {
                        it.v2phDirectory != null &&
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
        KuraDatabase.build(this)
    }

    override val vaultStorage: VaultStorage by lazy {
        VaultStorage(this).apply { ensureNoMedia() }
    }

    val postDownloadManager: PostDownloadManager by lazy {
        PostDownloadManager(this, database, vaultStorage)
    }

    private val dcardCooldown by lazy { com.vdustr.kura.core.network.DcardCooldown.from(this) }

    val webViewBrowserFetcher: AndroidWebViewBrowserFetcher by lazy {
        AndroidWebViewBrowserFetcher(this, dcardCooldown)
    }

    val sourceRegistry: SourceRegistry by lazy {
        createSourceRegistry(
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
                        val data = chain.request.data
                        val source = (data as? BrowserImageRequest)?.refererUrl
                            ?: chain.request.httpHeaders[RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN]
                        if (source == null) chain.proceed() else transfers.run(source) { chain.proceed() }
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

    override suspend fun archiveMedia(task: DownloadTaskEntity, item: DownloadItemEntity): File =
        withContext(Dispatchers.IO) {
            transfers.run(task.sourceUrl) {
                val disk = imageLoader.diskCache
                fun save(input: java.io.InputStream, mime: String?): File {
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
                disk?.openSnapshot(item.url)?.use { snapshot ->
                    return@run disk.fileSystem.read(snapshot.data) { save(inputStream(), null) }
                }
                val uri = android.net.Uri.parse(task.sourceUrl)
                val headers = NetworkHeaders.Builder()
                    .set(RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN, "${uri.scheme}://${uri.authority}/")
                    .set(RefererPolicyInterceptor.HEADER_REFERER_POLICY, item.refererPolicy).build()
                val request = ImageRequest.Builder(this@KuraApplication).data(item.url).httpHeaders(headers).build()
                val options = Options(context = this@KuraApplication, diskCacheKey = item.url, extras = request.extras)
                suspend fun fetch(browser: Boolean): SourceFetchResult {
                    val data = if (browser) BrowserImageRequest(item.url, task.sourceUrl) else item.url.toUri()
                    val fetcher = imageLoader.components.newFetcher(data, options, imageLoader)?.first
                    return fetcher?.fetch() as? SourceFetchResult
                        ?: throw IOException("No media source")
                }
                val result = try {
                    fetch(item.fetchViaBrowser == true)
                } catch (failure: IOException) {
                    if (item.fetchViaBrowser != null) throw failure
                    fetch(true)
                }
                result.source.use { save(it.source().inputStream(), result.mimeType) }
            }
        }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader
}

internal fun resolveHiddenSites(
    order: List<SiteId>,
    hiddenNames: Set<String>,
    enabledDirectories: Set<String>,
): Set<SiteId> {
    val hidden = order.filterTo(mutableSetOf()) {
        if (it.v2phDirectory != null) it.name !in enabledDirectories else it.name in hiddenNames
    }
    if (hidden.size == order.size) order.firstOrNull()?.let(hidden::remove)
    return hidden
}
