package com.vdustr.kura.core.model

import kotlinx.serialization.Serializable

/** Supported v1 source identifiers. */
@Serializable
enum class SiteId(
    val displayName: String,
    val v2phDirectory: String? = null,
    val jkfBoardId: String? = null,
    val jkfWallChild: Boolean = false,
) {
    PTT_BEAUTY("PTT 表特"),
    JKF_CLASSIC_BEAUTY("JKF 經典美圖", jkfBoardId = "1140"),
    JKF_COOL_PHOTO("JKF 清涼寫真", jkfBoardId = "234"),
    JKF_STOCKINGS("JKF 絲襪美腿", jkfBoardId = "603"),
    JKF_SEXY("JKF 性感激情", jkfBoardId = "525"),
    JKF_WESTERN("JKF 歐美寫真", jkfBoardId = "661"),
    JKF_AI_PHOTO("JKF AI寫真", jkfBoardId = "1411"),
    JKF_COMICS("JKF 情色卡漫", jkfBoardId = "1399"),
    JKF_BEAUTY_WALL("JKF 美女牆", jkfBoardId = "573"),
    JKF_SOCIAL("JKF IG推特美女", jkfBoardId = "520", jkfWallChild = true),
    JKF_ASIAN_PICKS("JKF 亞洲精選美女", jkfBoardId = "393", jkfWallChild = true),
    JKF_GLOBAL_PICKS("JKF 全球精選美女", jkfBoardId = "522", jkfWallChild = true),
    JKF_ASIAN_AMATEURS("JKF 亞洲素人美女", jkfBoardId = "574", jkfWallChild = true),
    JKF_SHOWGIRLS("JKF 亞洲ShowGirl", jkfBoardId = "587", jkfWallChild = true),
    JKF_COSPLAYERS("JKF 亞洲Coser", jkfBoardId = "640", jkfWallChild = true),
    DCARD_SEX("Dcard 西斯"),
    EVERIA("Everia"),
    BUONDUA("Buondua"),
    V2PH("v2ph"),
    COSPLAYTELE("CosplayTele"),
    FOURKHD("4KHD"),
    MISSKON("MissKon"),
    ELITEBABES("EliteBabes"),
    PORNPICS("PornPics"),
    V2PH_SEXY_GIRLS("V2PH・性感美女", "/category/sexy-girls"),
    V2PH_NVSHEN("V2PH・女神", "/category/nvshen"),
    V2PH_SHORT_HAIR("V2PH・短髮", "/category/short-hair"),
    V2PH_PURE("V2PH・清純", "/category/pure"),
    V2PH_UNDERWEAR_BEAUTY("V2PH・內衣美女", "/category/underwear-beauty"),
    V2PH_MAGAZINE("V2PH・雜誌", "/category/magazine"),
    V2PH_GLAMOUR_MODELS("V2PH・嫩模", "/category/glamour-models"),
    V2PH_BEAUTIFUL_LEGS("V2PH・美腿", "/category/beautiful-legs"),
    V2PH_JAPANESE_GIRLS("V2PH・日本少女", "/category/japanese-girls"),
    V2PH_BEST_QUALITY("V2PH・極品", "/category/best-quality"),
    V2PH_OUTSIDE("V2PH・外拍", "/category/outside"),
    V2PH_BIKINI_GIRLS("V2PH・比基尼", "/category/bikini-girls"),
    V2PH_CHINA("V2PH・中國大陸", "/country/china"),
    V2PH_JAPAN("V2PH・日本", "/country/japan"),
    V2PH_SOUTH_KOREA("V2PH・韓國", "/country/south-korea"),
    V2PH_TAIWAN("V2PH・台灣", "/country/taiwan"),
    V2PH_THAILAND("V2PH・泰國", "/country/thailand"),
    V2PH_EUROPE("V2PH・歐美", "/country/europe"),
    ;

    val hiddenByDefault: Boolean get() = v2phDirectory != null || jkfWallChild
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
    val originalUrl: String? = null,
) {
    val sourceUrl: String get() = originalUrl ?: url
}

fun isGalleryMedia(site: SiteId, url: String): Boolean {
    if (site != SiteId.MISSKON) return true
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return true
    return !uri.host.equals("misskon.com", true) || uri.path != "/media/2024/06/dlp1.gif"
}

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
    val gallerySettled: Boolean? = null,
    val inspectionUrl: String? = null,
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
