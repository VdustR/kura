package com.vdustr.kura.source.jkf

import com.vdustr.kura.core.model.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JkfLookTest {
    @Test
    fun `only matching image articles on supported boards enter the reader`() {
        val body = """{"content":{"id":123,"boardId":1140,"boardConfig":{"adultConfirmType":1},
            "coverType":1,"attachments":[{"fileType":1}],"title":"Album"}}"""
        assertEquals(SiteId.JKF_CLASSIC_BEAUTY, lookArticle(body, "123")?.siteId)
        assertEquals("https://jkforum.net/p/thread-123-1-1.html", lookArticle(body, "123")?.url)
        val public = body.replace("Type\":1}", "Type\":0}")
        assertEquals("https://jkforum.net/thread-123-1-1.html", lookArticle(public, "123")?.url)
        assertNull(lookArticle(body, "321"))
        assertNull(lookArticle(body.replace("fileType\":1", "fileType\":2"), "123"))
        assertNull(lookArticle(body.replace("1140", "1234"), "123"))
    }
}
