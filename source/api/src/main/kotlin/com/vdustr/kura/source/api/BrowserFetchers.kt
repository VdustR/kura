package com.vdustr.kura.source.api

data class BrowserLink(
    val url: String,
    val text: String = "",
    val imageUrl: String? = null,
    val imageCount: Int? = null,
)

sealed interface BrowserPageResult {
    data object Unavailable : BrowserPageResult

    data class Success(
        val finalUrl: String,
        val text: String,
        val imageUrls: List<String>,
        val links: List<BrowserLink> = emptyList(),
        val restricted: Boolean = false,
        val gallerySettled: Boolean? = null,
    ) : BrowserPageResult

    data class VerificationRequired(val url: String, val reason: String) : BrowserPageResult

    data class Error(val message: String) : BrowserPageResult
}

/**
 * Extracts rendered text and image URLs from a live Chromium WebView session
 * sharing `CookieManager`, `localStorage`, and browser TLS fingerprints.
 */
interface BrowserPageFetcher {
    suspend fun extractRenderedPage(
        url: String,
        maxWaitMs: Long = 10_000L,
        collectJkfGallery: Boolean = false,
    ): BrowserPageResult
}

sealed interface BrowserImageResult {
    data class Success(val bytes: ByteArray, val mimeType: String?) : BrowserImageResult

    data class Error(val message: String) : BrowserImageResult
}

/**
 * Fetches image bytes inside the exact same Chromium WebView session
 * instead of bypassing the browser with a separate HTTP client.
 */
interface BrowserImageFetcher {
    suspend fun fetchImageBytes(url: String, refererUrl: String? = null): BrowserImageResult
}
