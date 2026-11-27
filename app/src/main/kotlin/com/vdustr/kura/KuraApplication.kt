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
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.prefetch.AndroidNetworkPolicyChecker
import com.vdustr.kura.core.prefetch.CoilMediaPrefetchTarget
import com.vdustr.kura.core.prefetch.SmartPrefetcher
import com.vdustr.kura.source.api.CachingSiteSource
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.ptt.PttBeautySource
import okhttp3.OkHttpClient

class KuraApplication : Application(), SingletonImageLoader.Factory, DownloadDependenciesProvider {

    override val okHttpClient: OkHttpClient by lazy {
        KuraHttpClientFactory.create()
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

    val pttBeautySource: SiteSource by lazy {
        CachingSiteSource(
            delegate = PttBeautySource(
                okHttpClient = okHttpClient,
                mediaResolver = mediaResolver,
            ),
        )
    }

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(this)
            .components {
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

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader
}
