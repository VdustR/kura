package com.vdustr.kura.core.model

import kotlinx.serialization.Serializable

/** Supported v1 source identifiers. */
@Serializable
enum class SiteId(val displayName: String) {
    PTT_BEAUTY("PTT 表特"),
    JKF_CLASSIC_BEAUTY("JKF 經典美圖"),
    JKF_COOL_PHOTO("JKF 清涼寫真"),
    DCARD_SEX("Dcard 西斯"),
    EVERIA("Everia"),
    BUONDUA("Buondua"),
    V2PH("v2ph"),
    COSPLAYTELE("CosplayTele"),
    FOURKHD("4KHD"),
    MISSKON("MissKon"),
    ELITEBABES("EliteBabes"),
    PORNPICS("PornPics"),
}

@Serializable
data class Board(val siteId: SiteId, val boardKey: String, val title: String, val isAdult: Boolean = true)

@Serializable
data class PostSummary(
    val id: String,
    val siteId: SiteId,
    val boardKey: String,
    val title: String,
    val author: String,
    val url: String,
    val coverUrl: String? = null,
    val coverFetchViaBrowser: Boolean = false,
    val imageCountHint: Int? = null,
    val publishedAtLabel: String? = null,
    val pushCount: Int? = null,
) {
    fun withFallbackCover(media: MediaItem?): PostSummary {
        if (!coverUrl.isNullOrBlank() || media == null) return this
        return copy(coverUrl = media.thumbnailUrl ?: media.url, coverFetchViaBrowser = media.fetchViaBrowser)
    }
}

@Serializable
enum class MediaType {
    IMAGE,
    ANIMATED_VIDEO,
}

@Serializable
data class MediaItem(
    val id: String,
    val url: String,
    val thumbnailUrl: String? = null,
    val type: MediaType = MediaType.IMAGE,
    val refererPolicy: RefererPolicy = RefererPolicy.NONE,
    val fetchViaBrowser: Boolean = false,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class BrowserImageRequest(val url: String, val refererUrl: String? = null)

@Serializable
enum class RefererPolicy {
    /** Strip Referer header (required for Imgur to avoid HTTP 403). */
    NONE,

    /** Send source origin Referer if required by host. */
    SOURCE_ORIGIN,
}

@Serializable
data class PostDetail(
    val summary: PostSummary,
    val bodyText: String = "",
    val mediaItems: List<MediaItem> = emptyList(),
)

/** Explicit typed failures surfaced to UI without hiding verification gates. */
sealed interface FetchFailure {
    data object WebViewUnavailable : FetchFailure {
        const val MESSAGE = "請安裝或啟用系統 WebView，再重試此操作。"
    }

    data class VerificationRequired(val siteId: SiteId, val verificationUrl: String, val reason: String) : FetchFailure

    data class HttpError(val statusCode: Int, val message: String) : FetchFailure

    data class NetworkError(val message: String) : FetchFailure

    data class ParseError(val message: String) : FetchFailure
}
