package com.vdustr.kura.core.media

import com.vdustr.kura.core.model.MediaType
import com.vdustr.kura.core.model.RefererPolicy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultMediaResolverTest {

    private val resolver = DefaultMediaResolver()

    @Test
    fun `i imgur strips referer and converts gifv to mp4`() = runTest {
        val jpg = resolver.resolve("https://i.imgur.com/SUWVn37.jpg", 0)
        assertNotNull(jpg)
        assertEquals("https://i.imgur.com/SUWVn37.jpg", jpg!!.url)
        assertEquals(RefererPolicy.NONE, jpg.refererPolicy)
        assertEquals(MediaType.IMAGE, jpg.type)

        val gifv = resolver.resolve("https://i.imgur.com/abc123.gifv", 1)
        assertNotNull(gifv)
        assertEquals("https://i.imgur.com/abc123.mp4", gifv!!.url)
        assertEquals(MediaType.ANIMATED_VIDEO, gifv.type)
        assertEquals(RefererPolicy.NONE, gifv.refererPolicy)
    }

    @Test
    fun `imgur page link normalizes to i imgur direct image`() = runTest {
        val item = resolver.resolve("https://imgur.com/SUWVn37", 0)
        assertNotNull(item)
        assertEquals("https://i.imgur.com/SUWVn37.jpg", item!!.url)
        assertEquals(RefererPolicy.NONE, item.refererPolicy)
    }

    @Test
    fun `meee and mopix direct images resolve cleanly`() = runTest {
        val meee = resolver.resolve("https://i.meee.com.tw/J0AoJHF.jpg", 0)
        val mopix = resolver.resolve("https://i.mopix.cc/hucreX.jpg", 1)
        assertNotNull(meee)
        assertNotNull(mopix)
        assertEquals(MediaType.IMAGE, meee!!.type)
        assertEquals(MediaType.IMAGE, mopix!!.type)
    }

    @Test
    fun `jkf attachment url without extension resolves as image`() = runTest {
        val item = resolver.resolve("https://jkforum.net/attachment/169841208220210", 0)
        assertNotNull(item)
        assertEquals("https://jkforum.net/attachment/169841208220210", item!!.url)
        assertEquals(MediaType.IMAGE, item.type)
    }

    @Test
    fun `non media url returns null`() = runTest {
        assertNull(resolver.resolve("https://www.ptt.cc/bbs/Beauty/index.html", 0))
    }
}
