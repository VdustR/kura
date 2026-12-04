package com.vdustr.kura

import com.vdustr.kura.core.model.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArticleLinksTest {
    @Test
    fun `shares route articles and keep the original Look page`() {
        val look = "https://jkforum.net/p/look/780675001772896?slideIndex=2#item"
        fun resolve(text: String) = resolveSharedLink(text, emptyList(), SiteId.PTT_BEAUTY)
        assertEquals(LinkDestination.JkfLookup(look, "780675001772896"), resolve("來自 Chrome\n$look"))
        val alternate = "https://www.jkforum.net/look/123"
        assertEquals(LinkDestination.JkfLookup(alternate, "123"), resolve(alternate))
        val publicThread = "https://jkforum.net/thread-123-1-1.html"
        assertEquals(LinkDestination.JkfLookup(publicThread, "123"), resolve(publicThread))
        val post = resolve("標題 https://jkforum.net/p/thread-123-1-1.html") as LinkDestination.Reader
        assertEquals("123", post.post.id)
        assertNull(resolve("https://jkforum.net.example.com/look/123"))
        assertNull(resolve("https://user@jkforum.net/look/123"))
        assertNull(resolve("一般文字"))
    }

    @Test
    fun `album links open at the first page and JKF keeps the selected board`() {
        val v2ph = resolveArticleLink("v2ph.com/album/ax58xm4z.html?page=5", emptyList(), SiteId.PTT_BEAUTY)
        assertEquals("https://www.v2ph.com/album/ax58xm4z.html", v2ph?.url)
        val jkf =
            resolveArticleLink(
                "https://jkforum.net/p/thread-799871544866557-1-1.html",
                emptyList(),
                SiteId.JKF_CLASSIC_BEAUTY,
            )
        assertEquals("1140", jkf?.boardKey)
        assertEquals("799871544866557", jkf?.id)
    }

    @Test
    fun `rejects foreign hosts credentials unsupported schemes and directory links`() {
        for (raw in listOf(
            "https://user@v2ph.com/album/sample.html",
            "https://v2ph.com.example.org/album/a.html",
            "https://v2ph.com:8080/album/a.html",
            "javascript:alert(1)",
            "https://www.v2ph.com/country/china",
        )) {
            assertNull(raw, resolveArticleLink(raw, emptyList(), SiteId.V2PH))
        }
    }
}
