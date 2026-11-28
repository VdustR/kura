package com.vdustr.kura

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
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
 * app's Chromium WebView session (sharing cookies, localStorage, and TLS fingerprint)
 * and persists fetched bytes into Coil's L2 [DiskCache] so Feed, Reader, Viewer, and
 * batch downloads share the exact same cached images.
 */
class WebViewCoilFetcherFactory(private val browserImageFetcher: BrowserImageFetcher) :
    Fetcher.Factory<BrowserImageRequest> {

    override fun create(data: BrowserImageRequest, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher {
        val cacheKey = options.diskCacheKey ?: data.url
        val diskCache = imageLoader.diskCache

        if (options.diskCachePolicy.readEnabled && diskCache != null) {
            diskCache.openSnapshot(cacheKey)?.let { snapshot ->
                return@Fetcher SourceFetchResult(
                    source = ImageSource(
                        file = snapshot.data,
                        fileSystem = diskCache.fileSystem,
                        diskCacheKey = cacheKey,
                        closeable = snapshot,
                    ),
                    mimeType = null,
                    dataSource = DataSource.DISK,
                )
            }
        }

        when (val res = browserImageFetcher.fetchImageBytes(data.url, data.refererUrl)) {
            is BrowserImageResult.Success -> {
                if (options.diskCachePolicy.writeEnabled && diskCache != null) {
                    val snapshot = writeBytesToDiskCache(diskCache, cacheKey, res.bytes)
                    if (snapshot != null) {
                        return@Fetcher SourceFetchResult(
                            source = ImageSource(
                                file = snapshot.data,
                                fileSystem = diskCache.fileSystem,
                                diskCacheKey = cacheKey,
                                closeable = snapshot,
                            ),
                            mimeType = res.mimeType,
                            dataSource = DataSource.NETWORK,
                        )
                    }
                }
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

    private fun writeBytesToDiskCache(diskCache: DiskCache, cacheKey: String, bytes: ByteArray): DiskCache.Snapshot? {
        val editor = diskCache.openEditor(cacheKey) ?: return null
        return try {
            diskCache.fileSystem.write(editor.data) {
                write(bytes)
            }
            editor.commitAndOpenSnapshot()
        } catch (_: Exception) {
            runCatching { editor.abort() }
            null
        }
    }
}
