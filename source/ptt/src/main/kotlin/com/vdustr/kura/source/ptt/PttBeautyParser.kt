package com.vdustr.kura.source.ptt

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import org.jsoup.Jsoup

object PttBeautyParser {

    fun parseBoardPage(html: String, boardKey: String, baseUrl: String = DEFAULT_BASE_URL): PostPage {
        val doc = Jsoup.parse(html, baseUrl)
        val container = doc.selectFirst("div.r-list-container")
        val posts = mutableListOf<PostSummary>()

        if (container != null) {
            for (child in container.children()) {
                if (child.hasClass("r-list-sep")) {
                    // Stop before pinned bottom announcements.
                    break
                }
                if (!child.hasClass("r-ent")) continue

                val link = child.selectFirst("div.title a[href]") ?: continue
                val href = link.attr("href").trim()
                if (href.isEmpty()) continue

                val fullUrl = link.absUrl("href").ifBlank { resolveUrl(baseUrl, href) }
                val id = href.substringAfterLast('/').removeSuffix(".html").ifBlank { href }
                val title = link.text().trim()
                val author = child.selectFirst("div.meta div.author")?.text()?.trim().orEmpty().ifEmpty { "-" }
                val dateLabel = child.selectFirst("div.meta div.date")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val pushCount = parsePushCount(child.selectFirst("div.nrec")?.text())

                posts.add(
                    PostSummary(
                        id = id,
                        siteId = SiteId.PTT_BEAUTY,
                        boardKey = boardKey,
                        title = title,
                        author = author,
                        url = fullUrl,
                        publishedAtLabel = dateLabel,
                        pushCount = pushCount,
                    ),
                )
            }
        }

        val prevCursor = doc.select("div.btn-group-paging a")
            .firstOrNull { it.text().contains("上頁") }
            ?.attr("href")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        return PostPage(
            items = posts.asReversed(),
            nextCursor = prevCursor,
        )
    }

    suspend fun parsePostDetail(html: String, summary: PostSummary, mediaResolver: MediaResolver): PostDetail {
        val doc = Jsoup.parse(html, summary.url)
        val mainContent = doc.selectFirst("#main-content")?.clone()
            ?: return PostDetail(summary = summary)

        mainContent.select("div.article-metaline, div.article-metaline-right, div.push").remove()

        var footer = false
        for (node in mainContent.childNodes().toList()) {
            if (footer) {
                node.remove()
            } else if (node is org.jsoup.nodes.TextNode) {
                val text = node.wholeText
                val separator = Regex("(?m)^\\h*--\\h*\\r?$").find(text)
                if (separator != null) {
                    node.text(text.substring(0, separator.range.first))
                    footer = true
                }
            } else if (node is org.jsoup.nodes.Element &&
                node.hasClass("f2") &&
                node.text().startsWith("※ 發信站")
            ) {
                node.remove()
                footer = true
            }
        }

        val candidateUrls = mutableListOf<String>()
        for (el in mainContent.select("a[href], img[src]")) {
            val rawUrl = when (el.tagName().lowercase()) {
                "a" -> el.absUrl("href").ifBlank { el.attr("href") }
                "img" -> el.absUrl("src").ifBlank { el.attr("src") }
                else -> ""
            }.trim()
            if (rawUrl.isNotEmpty()) {
                candidateUrls.add(rawUrl)
            }
        }

        val seenMediaUrls = LinkedHashSet<String>()
        val mediaItems = mutableListOf<MediaItem>()
        for ((rawIndex, url) in candidateUrls.withIndex()) {
            val resolved = mediaResolver.resolve(url, rawIndex) ?: continue
            if (seenMediaUrls.add(resolved.url)) {
                val seqIndex = mediaItems.size
                mediaItems.add(resolved.copy(id = "${summary.id}-$seqIndex"))
            }
        }

        mainContent.select("div.richcontent, span.f2").remove()
        val bodyText = mainContent.text()
            .substringBefore("-- ※")
            .trim()

        return PostDetail(
            summary = summary.withFallbackCover(mediaItems.firstOrNull()).copy(
                imageCountHint = mediaItems.size,
            ),
            bodyText = bodyText,
            mediaItems = mediaItems,
        )
    }

    internal fun parsePushCount(raw: String?): Int {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return 0
        if (text == "爆") return 100
        if (text == "XX") return -100
        if (text.startsWith("X") && text.length >= 2) {
            val digit = text.substring(1).toIntOrNull() ?: return -10
            return -digit * 10
        }
        return text.toIntOrNull() ?: 0
    }

    internal fun isOver18Gate(finalUrl: String, html: String): Boolean {
        if (finalUrl.contains("/ask/over18", ignoreCase = true)) return true
        return html.contains("action=\"/ask/over18\"", ignoreCase = true) ||
            html.contains("name=\"yes\" value=\"yes\"", ignoreCase = true)
    }

    internal fun resolveUrl(baseUrl: String, pathOrUrl: String): String {
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            return pathOrUrl
        }
        val cleanBase = baseUrl.trimEnd('/')
        val cleanPath = if (pathOrUrl.startsWith('/')) pathOrUrl else "/$pathOrUrl"
        return "$cleanBase$cleanPath"
    }

    private const val DEFAULT_BASE_URL = "https://www.ptt.cc"
}
