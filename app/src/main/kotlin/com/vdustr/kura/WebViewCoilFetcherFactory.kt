package com.vdustr.kura

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.source.api.BrowserImageFetcher
import com.vdustr.kura.source.api.BrowserImageResult
import okio.Buffer
import okio.FileSystem

/**
 * Coil 3 [Fetcher.Factory] for [BrowserImageRequest] that loads image bytes inside the
 * app's Chromium WebView session (sharing cookies, localStorage, and TLS fingerprint).
 */
class WebViewCoilFetcherFactory(
    private val browserImageFetcher: BrowserImageFetcher,
) : Fetcher.Factory<BrowserImageRequest> {

    override fun create(
        data: BrowserImageRequest,
        options: Options,
        imageLoader: ImageLoader,
    ): Fetcher {
        return Fetcher {
            when (val res = browserImageFetcher.fetchImageBytes(data.url, data.refererUrl)) {
                is BrowserImageResult.Success -> {
                    val buffer = Buffer().write(res.bytes)
                    SourceFetchResult(
                        source = ImageSource(source = buffer, fileSystem = FileSystem.SYSTEM),
                        mimeType = res.mimeType,
                        dataSource = DataSource.NETWORK,
                    )
                }
                is BrowserImageResult.Error -> {
                    throw IllegalStateException(res.message)
                }
            }
        }
    }
}
