package com.vdustr.kura

import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private data class ArticleRoute(val site: SiteId, val board: String, val path: Regex)

private val articleRoutes = mapOf(
    "ptt.cc" to ArticleRoute(SiteId.PTT_BEAUTY, "Beauty", Regex("/bbs/Beauty/(M[.][0-9]+[.]A[.][a-fA-F0-9]+)[.]html")),
    "jkforum.net" to ArticleRoute(SiteId.JKF_COOL_PHOTO, "234", Regex("/(?:p/)?thread-([0-9]+)-[0-9]+-[0-9]+[.]html")),
    "dcard.tw" to ArticleRoute(SiteId.DCARD_SEX, "sex", Regex("/f/sex/p/([0-9]+)")),
    "v2ph.com" to ArticleRoute(SiteId.V2PH, "all", Regex("/album/([A-Za-z0-9_-]+)(?:[.]html)?/?")),
    "everia.club" to ArticleRoute(SiteId.EVERIA, "latest", Regex("/[0-9]{4}/[0-9]{2}/[0-9]{2}/([^/]+)/?")),
    "buondua.com" to ArticleRoute(SiteId.BUONDUA, "latest", Regex("/[^/]+-([0-9]+)/?")),
    "cosplaytele.com" to ArticleRoute(SiteId.COSPLAYTELE, "latest", Regex("/([a-zA-Z0-9%_-]+-[a-zA-Z0-9%_-]+)/?")),
    "4khd.com" to ArticleRoute(SiteId.FOURKHD, "latest", Regex("/content/(?:[^/]+/)*([^/]+)[.]html(?:/[0-9]+)?/?")),
    "misskon.com" to ArticleRoute(SiteId.MISSKON, "latest", Regex("/([^/]+-[^/]+)/?")),
    "elitebabes.com" to ArticleRoute(SiteId.ELITEBABES, "archive", Regex("/([^/]+-[0-9]+)/?")),
    "pornpics.com" to ArticleRoute(SiteId.PORNPICS, "japanese", Regex("/galleries/[^/]+-([0-9]+)/?")),
)

internal sealed interface LinkDestination {
    data class Reader(val post: PostSummary) : LinkDestination
    data class Look(val url: String) : LinkDestination
}

private val lookPath = Regex("/(?:p/)?look/[0-9]+/?")
private val sharedWords = Regex("\\s+")

internal fun resolveSharedLink(text: String, posts: List<PostSummary>, site: SiteId): LinkDestination? {
    for (word in text.trim().split(sharedWords)) {
        val input = word.removeSurrounding("<", ">").removeSurrounding("(", ")").removeSurrounding("「", "」")
        val url = (if ("://" in input) input else "https://$input").toHttpUrlOrNull() ?: continue
        if (url.host.removePrefix("www.") == "jkforum.net" &&
            lookPath.matches(url.encodedPath) &&
            url.username.isEmpty() &&
            url.password.isEmpty() &&
            url.port == (if (url.isHttps) 443 else 80)
        ) {
            return LinkDestination.Look(url.toString())
        }
        resolveArticleLink(input, posts, site)?.let { return LinkDestination.Reader(it) }
    }
    return null
}

internal fun resolveArticleLink(raw: String, knownPosts: List<PostSummary>, activeSite: SiteId): PostSummary? {
    val input = raw.trim()
    val url = (if ("://" in input) input else "https://$input").toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() ||
        url.password.isNotEmpty() ||
        url.port != (if (url.isHttps) 443 else 80)
    ) {
        return null
    }
    val host = url.host.removePrefix("www.")
    val route = articleRoutes[host] ?: return null
    val path = url.encodedPath
    knownPosts.firstOrNull {
        val known = it.url.toHttpUrlOrNull()
        known?.host?.removePrefix("www.") == host && known.encodedPath.trimEnd('/') == path.trimEnd('/')
    }?.let { return it }
    val id = route.path.matchEntire(path)?.groupValues?.get(1) ?: return null
    val classic = host == "jkforum.net" && activeSite == SiteId.JKF_CLASSIC_BEAUTY
    val site = if (classic) activeSite else route.site
    val canonical = url.newBuilder().scheme("https").port(443).query(null).fragment(null)
    if (host == "jkforum.net") canonical.host(host)
    if (site == SiteId.V2PH) canonical.host("www.v2ph.com")
    val title = url.pathSegments.lastOrNull { it.isNotBlank() }.orEmpty().removeSuffix(".html").replace('-', ' ')
    return PostSummary(id, site, if (classic) "1140" else route.board, title, "", canonical.build().toString())
}
