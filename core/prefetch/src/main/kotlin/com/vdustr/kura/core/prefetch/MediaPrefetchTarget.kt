package com.vdustr.kura.core.prefetch

import android.content.Context
import android.net.Uri
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.network.RefererPolicyInterceptor

interface MediaPrefetchTarget {
    suspend fun prefetch(item: MediaItem, sourceOrigin: String?)
}

class CoilMediaPrefetchTarget(
    private val context: Context,
    private val imageLoader: ImageLoader,
) : MediaPrefetchTarget {

    override suspend fun prefetch(item: MediaItem, sourceOrigin: String?) {
        val origin = sourceOrigin?.let { raw ->
            runCatching {
                val parsed = Uri.parse(raw)
                if (parsed.scheme != null && parsed.host != null) {
                    "${parsed.scheme}://${parsed.host}/"
                } else {
                    null
                }
            }.getOrNull()
        }

        val dataModel: Any = if (item.fetchViaBrowser) {
            BrowserImageRequest(url = item.url, refererUrl = sourceOrigin)
        } else {
            item.url
        }

        val request = ImageRequest.Builder(context)
            .data(dataModel)
            .memoryCacheKey(item.url)
            .diskCacheKey(item.url)
            .memoryCachePolicy(CachePolicy.DISABLED) // Warm L2 Disk Cache without evicting visible L1 bitmaps
            .diskCachePolicy(CachePolicy.ENABLED)
            .httpHeaders(
                NetworkHeaders.Builder()
                    .set(RefererPolicyInterceptor.HEADER_REFERER_POLICY, item.refererPolicy.name)
                    .apply {
                        if (origin != null) {
                            set(RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN, origin)
                        }
                    }
                    .build(),
            )
            .build()

        imageLoader.execute(request)
    }
}
