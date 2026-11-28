package com.vdustr.kura

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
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
import com.vdustr.kura.core.prefetch.SmartPrefetcher
import com.vdustr.kura.feature.feed.resolveOrderedSites
import com.vdustr.kura.source.api.BrowserImageResult
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.api.SourceRegistry
import com.vdustr.kura.source.buondua.BuonduaSource
import com.vdustr.kura.source.cosplaytele.CosplayTeleSource
import com.vdustr.kura.source.dcard.AndroidWebViewJsonFetcher
import com.vdustr.kura.source.dcard.DcardSexSource
import com.vdustr.kura.source.elitebabes.EliteBabesSource
import com.vdustr.kura.source.everia.EveriaSource
import com.vdustr.kura.source.fourkhd.FourKhdSource
import com.vdustr.kura.source.jkf.JkfSource
import com.vdustr.kura.source.misskon.MissKonSource
import com.vdustr.kura.source.pornpics.PornPicsSource
import com.vdustr.kura.source.ptt.PttBeautySource
import com.vdustr.kura.source.v2ph.V2phSource
import okhttp3.OkHttpClient

class KuraApplication :
    Application(),
    SingletonImageLoader.Factory,
    DownloadDependenciesProvider {

    private val prefs by lazy {
        getSharedPreferences("kura_prefs", MODE_PRIVATE)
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

    val webViewBrowserFetcher: AndroidWebViewBrowserFetcher by lazy {
        AndroidWebViewBrowserFetcher(this)
    }

    val postDetailDiskStore by lazy {
        FilePostDetailDiskStore(cacheDir)
    }

    val sourceRegistry: SourceRegistry by lazy {
        SourceRegistry.build(diskStore = postDetailDiskStore) {
            register(
                PttBeautySource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                    minPushCountProvider = { pttMinPushCount },
                ),
            )
            register(
                JkfSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                    siteId = SiteId.JKF_CLASSIC_BEAUTY,
                    boardId = "1140",
                    boardTitle = "JKF 經典美圖",
                    browserPageFetcher = webViewBrowserFetcher,
                ),
            )
            register(
                JkfSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                    siteId = SiteId.JKF_COOL_PHOTO,
                    boardId = "234",
                    boardTitle = "JKF 清涼寫真",
                    browserPageFetcher = webViewBrowserFetcher,
                ),
            )
            register(
                DcardSexSource(
                    fetcher = AndroidWebViewJsonFetcher(this@KuraApplication),
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                EveriaSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                BuonduaSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                V2phSource(
                    browserPageFetcher = webViewBrowserFetcher,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                CosplayTeleSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                FourKhdSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                MissKonSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                EliteBabesSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
            register(
                PornPicsSource(
                    okHttpClient = okHttpClient,
                    mediaResolver = mediaResolver,
                ),
            )
        }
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
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("kura_image_cache"))
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .build()
    }

    val smartPrefetcher: SmartPrefetcher by lazy {
        SmartPrefetcher(
            mediaTarget = CoilMediaPrefetchTarget(this, imageLoader),
            policyChecker = AndroidNetworkPolicyChecker(this),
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
                    diskCache.fileSystem.write(editor.data) {
                        write(result.bytes)
                    }
                    editor.commit()
                }
            }
        }
        return result.bytes
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader
}
