package com.vdustr.kura.source.ptt

import com.vdustr.kura.core.media.DefaultMediaResolver
import com.vdustr.kura.core.model.MediaType
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.RefererPolicy
import com.vdustr.kura.core.model.SiteId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PttBeautyParserTest {

    private val mediaResolver = DefaultMediaResolver()

    @Test
    fun `parseBoardPage parses posts newest-first, skips deleted and pinned posts, and extracts prev cursor`() {
        val html = """
            <html><body>
            <div class="btn-group btn-group-paging">
                <a class="btn wide" href="/bbs/Beauty/index1.html">最舊</a>
                <a class="btn wide" href="/bbs/Beauty/index4001.html">&lsaquo; 上頁</a>
                <a class="btn wide disabled">下頁 &rsaquo;</a>
                <a class="btn wide" href="/bbs/Beauty/index.html">最新</a>
            </div>
            <div class="r-list-container action-bar-margin bbs-screen">
                <div class="r-ent">
                    <div class="title"><a href="/bbs/Beauty/M.1000.A.001.html">[正妹] 舊貼文</a></div>
                    <div class="meta"><div class="author">alice</div><div class="date">11/25</div></div>
                </div>
                <div class="r-ent">
                    <div class="title">(本文已被刪除) [bob]</div>
                    <div class="meta"><div class="author">-</div><div class="date">11/25</div></div>
                </div>
                <div class="r-ent">
                    <div class="title"><a href="/bbs/Beauty/M.1001.A.002.html">[正妹] 最新貼文</a></div>
                    <div class="meta"><div class="author">charlie</div><div class="date">11/26</div></div>
                </div>
                <div class="r-list-sep"></div>
                <div class="r-ent">
                    <div class="title"><a href="/bbs/Beauty/M.0001.A.000.html">[公告] 板規</a></div>
                    <div class="meta"><div class="author">mod</div><div class="date"> 1/01</div></div>
                </div>
            </div>
            </body></html>
        """.trimIndent()

        val page = PttBeautyParser.parseBoardPage(html, boardKey = "Beauty")
        assertEquals("/bbs/Beauty/index4001.html", page.nextCursor)
        assertEquals(2, page.items.size)
        assertEquals("M.1001.A.002", page.items[0].id)
        assertEquals("[正妹] 最新貼文", page.items[0].title)
        assertEquals("charlie", page.items[0].author)
        assertEquals("11/26", page.items[0].publishedAtLabel)
        assertEquals("https://www.ptt.cc/bbs/Beauty/M.1001.A.002.html", page.items[0].url)
        assertEquals("M.1000.A.001", page.items[1].id)
    }

    @Test
    fun `parsePostDetail deduplicates richcontent mirrors, ignores push links, and preserves order`() = runTest {
        val html = """
            <html><body>
            <div id="main-content" class="bbs-screen bbs-content">
                <div class="article-metaline"><span class="article-meta-tag">作者</span><span class="article-meta-value">asxc</span></div>
                <div class="article-metaline-right"><span class="article-meta-tag">看板</span><span class="article-meta-value">Beauty</span></div>
                <div class="article-metaline"><span class="article-meta-tag">標題</span><span class="article-meta-value">[正妹] 測試</span></div>
                <div class="article-metaline"><span class="article-meta-tag">時間</span><span class="article-meta-value">Thu Nov 26 2026</span></div>
                內文第一行
                <a href="https://i.mopix.cc/hucreX.jpg">https://i.mopix.cc/hucreX.jpg</a>
                <div class="richcontent"><img src="https://i.mopix.cc/hucreX.jpg" /></div>
                <a href="https://imgur.com/SUWVn37">https://imgur.com/SUWVn37</a>
                <a href="https://i.meee.com.tw/J0AoJHF.jpg">https://i.meee.com.tw/J0AoJHF.jpg</a>
                <a href="https://pbs.twimg.com/media/AbCdEfG.jpg">https://pbs.twimg.com/media/AbCdEfG.jpg</a>
                --
                Signature <a href="https://i.imgur.com/signature.jpg">signature</a>
                <span class="f2">※ 發信站: 批踢踢實業坊(ptt.cc)</span>
                <div class="push"><span class="push-content">: <a href="https://i.imgur.com/spam.jpg">spam</a></span></div>
            </div>
            </body></html>
        """.trimIndent()

        val summary = PostSummary(
            id = "M.1001.A.002",
            siteId = SiteId.PTT_BEAUTY,
            boardKey = "Beauty",
            title = "[正妹] 測試",
            author = "asxc",
            url = "https://www.ptt.cc/bbs/Beauty/M.1001.A.002.html",
        )

        val detail = PttBeautyParser.parsePostDetail(html, summary, mediaResolver)
        assertEquals(4, detail.mediaItems.size)
        assertEquals(
            listOf(
                "https://i.mopix.cc/hucreX.jpg",
                "https://i.imgur.com/SUWVn37.jpg",
                "https://i.meee.com.tw/J0AoJHF.jpg",
                "https://pbs.twimg.com/media/AbCdEfG.jpg",
            ),
            detail.mediaItems.map { it.url },
        )
        assertTrue(detail.mediaItems.all { it.refererPolicy == RefererPolicy.NONE })
        assertTrue(detail.mediaItems.all { it.type == MediaType.IMAGE })
        assertEquals("https://i.mopix.cc/hucreX.jpg", detail.summary.coverUrl)
        assertEquals(4, detail.summary.imageCountHint)
    }
}
