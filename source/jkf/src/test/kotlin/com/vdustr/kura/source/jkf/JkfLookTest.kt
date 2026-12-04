package com.vdustr.kura.source.jkf

import com.vdustr.kura.core.model.SiteId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JkfLookTest {
    @Test
    fun `public attachment gallery requires matching unrestricted article and active referenced images`() {
        val body = """{"content":{"id":123,"boardId":520,"boardConfig":{"adultConfirmType":0},
            "price":0,"readPermission":0,"mediaPresentationMode":1,"coverType":1,"title":"Gallery",
            "content":"[img]42[/img][img]41[/img][img]43[/img][img]42[/img]",
            "attachments":[{"fileType":1,"source":"41","status":1,"state":0},{"fileType":1,"source":"42","status":1,"state":0},
            {"fileType":1,"source":"43","status":0,"state":0},{"fileType":1,"source":"44","status":1,"state":0}]}}"""
        val summary = requireNotNull(lookArticle(body, "123"))
        assertEquals(listOf("42", "41"), parsePublicGallery(body, summary)?.ids)
        assertEquals(emptyList<String>(), parsePublicGallery(body, summary.copy(boardKey = "522"))?.ids)
        assertNull(
            parsePublicGallery(body.replace("\"mediaPresentationMode\":1", "\"mediaPresentationMode\":0"), summary),
        )
        listOf("price", "readPermission", "adultConfirmType").forEach { field ->
            assertEquals(
                emptyList<String>(),
                parsePublicGallery(body.replace("\"$field\":0", "\"$field\":1"), summary)?.ids,
            )
        }
        assertEquals(emptyList<String>(), parsePublicGallery(body.replace("[img]42", "[hide][img]42"), summary)?.ids)
    }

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
