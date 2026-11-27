package com.vdustr.kura.core.media

import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.MediaType
import com.vdustr.kura.core.model.RefererPolicy
import java.net.URI

/**
 * Normalizes raw media URLs found across forum posts into fetchable [MediaItem]s
 * with host-specific Referer policies.
 */
/**
 * Pluggable rule allowing individual site modules to contribute host/CDN URL normalization
 * without modifying [DefaultMediaResolver].
 */
fun interface MediaUrlRule {
    fun resolve(uri: URI, rawUrl: String, index: Int): MediaItem?
}

interface MediaResolver {
    suspend fun resolve(rawUrl: String, index: Int): MediaItem?
}

class DefaultMediaResolver(private val extraRules: List<MediaUrlRule> = emptyList()) : MediaResolver {

    override suspend fun resolve(rawUrl: String, index: Int): MediaItem? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path.orEmpty()
        val lowerPath = path.lowercase()

        // Imgur: strip Referer (PTT Referer returns HTTP 403 per source-probes.md).
        if (host == "imgur.com" || host == "www.imgur.com" || host == "m.imgur.com") {
            // Skip album/gallery links here until album expansion is wired; direct single IDs normalize to i.imgur.com.
            if (lowerPath.startsWith("/a/") || lowerPath.startsWith("/gallery/")) {
                return null
            }
            val id = path.trim('/').substringBefore('.').takeIf { it.isNotEmpty() } ?: return null
            val isAnimated = lowerPath.endsWith(".gifv") || lowerPath.endsWith(".mp4")
            val normalizedUrl = if (isAnimated) {
                "https://i.imgur.com/$id.mp4"
            } else {
                "https://i.imgur.com/$id.jpg"
            }
            return MediaItem(
                id = "imgur-$id-$index",
                url = normalizedUrl,
                type = if (isAnimated) MediaType.ANIMATED_VIDEO else MediaType.IMAGE,
                refererPolicy = RefererPolicy.NONE,
            )
        }

        if (host == "i.imgur.com") {
            val isAnimated = lowerPath.endsWith(".gifv") || lowerPath.endsWith(".mp4")
            val normalizedUrl = if (lowerPath.endsWith(".gifv")) {
                trimmed.replace(Regex("\\.gifv$", RegexOption.IGNORE_CASE), ".mp4")
            } else {
                trimmed
            }
            return MediaItem(
                id = "i-imgur-${path.trim('/')}-$index",
                url = normalizedUrl,
                type = if (isAnimated) MediaType.ANIMATED_VIDEO else MediaType.IMAGE,
                refererPolicy = RefererPolicy.NONE,
            )
        }

        // Known direct image hosts observed across PTT, JKF, and Dcard.
        val isDirectImageExt = IMAGE_EXTENSIONS.any { lowerPath.endsWith(it) }
        val isKnownImageHost = host in DIRECT_IMAGE_HOSTS ||
            host.endsWith(".mymyatt.net") ||
            host.endsWith(".mymypic.net")
        val isTwitterMedia = host == "pbs.twimg.com" && lowerPath.startsWith("/media/")
        val isJkfAttachment = (host == "jkforum.net" || host == "www.jkforum.net") &&
            lowerPath.startsWith("/attachment/")

        if (isDirectImageExt || isKnownImageHost || isTwitterMedia || isJkfAttachment) {
            return MediaItem(
                id = "$host-$index",
                url = trimmed,
                type = if (lowerPath.endsWith(".mp4")) MediaType.ANIMATED_VIDEO else MediaType.IMAGE,
                refererPolicy = RefererPolicy.NONE,
            )
        }

        for (rule in extraRules) {
            rule.resolve(uri = uri, rawUrl = trimmed, index = index)?.let { return it }
        }

        return null
    }

    private companion object {
        val IMAGE_EXTENSIONS = setOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".mp4")
        val DIRECT_IMAGE_HOSTS = setOf(
            "i.meee.com.tw",
            "i.mopix.cc",
            "i.ibb.co",
            "i.postimg.cc",
            "i.urusai.cc",
            "megapx-assets.dcard.tw",
        )
    }
}
