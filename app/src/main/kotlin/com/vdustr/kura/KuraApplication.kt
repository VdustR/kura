package com.vdustr.kura

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.vdustr.kura.core.database.KuraDatabase
import com.vdustr.kura.core.download.DownloadDependenciesProvider
import com.vdustr.kura.core.download.PostDownloadManager
import com.vdustr.kura.core.download.VaultStorage
import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.core.network.AndroidWebViewBrowserFetcher
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.prefetch.AndroidNetworkPolicyChecker
import com.vdustr.kura.core.prefetch.CoilMediaPrefetchTarget
import com.vdustr.kura.core.prefetch.NetworkPrefetchMode
import com.vdustr.kura.core.prefetch.SmartPrefetcher
import com.vdustr.kura.feature.feed.resolveOrderedSites
import com.vdustr.kura.source.api.BrowserImageResult
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceRegistry
import com.vdustr.kura.source.dcard.AndroidWebViewJsonFetcher
import com.vdustr.kura.source.ptt.PttBeautySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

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

    override val okHttpClient: OkHttpClient by lazy {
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

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(this)
            .components {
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

    override fun readCachedMediaBytes(url: String): ByteArray? {
        val diskCache = imageLoader.diskCache ?: return null
        val snapshot = diskCache.openSnapshot(url) ?: return null
        return snapshot.use {
            runCatching {
                diskCache.fileSystem.read(it.data) {
                    readByteArray()
                }
            }.getOrNull()
        }
    }

    override suspend fun fetchMediaViaBrowser(url: String, refererUrl: String?): ByteArray? {
        val result = webViewBrowserFetcher.fetchImageBytes(url, refererUrl)
        if (result !is BrowserImageResult.Success) return null
        val diskCache = imageLoader.diskCache
        if (diskCache != null) {
            runCatching {
                val editor = diskCache.openEditor(url)
                if (editor != null) {
                    try {
                        diskCache.fileSystem.write(editor.data) { write(result.bytes) }
                        editor.commit()
                    } catch (failure: Exception) {
                        runCatching { editor.abort() }
                        throw failure
                    }
                }
            }
        }
        return result.bytes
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
