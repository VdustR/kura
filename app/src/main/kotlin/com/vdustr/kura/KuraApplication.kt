package com.vdustr.kura

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.source.api.CachingSiteSource
import com.vdustr.kura.source.api.SiteSource
import com.vdustr.kura.source.ptt.PttBeautySource
import okhttp3.OkHttpClient

class KuraApplication : Application(), SingletonImageLoader.Factory {

    val okHttpClient: OkHttpClient by lazy {
        KuraHttpClientFactory.create()
    }

    val mediaResolver by lazy {
        DefaultMediaResolver()
    }

    val pttBeautySource: SiteSource by lazy {
        CachingSiteSource(
            delegate = PttBeautySource(
                okHttpClient = okHttpClient,
                mediaResolver = mediaResolver,
            ),
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("kura_image_cache"))
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
