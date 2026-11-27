package com.vdustr.kura.core.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeCookieStore : CookieStore {
    private val store = mutableMapOf<String, MutableList<String>>()
    var flushCount: Int = 0
        private set

    override fun getCookie(url: String): String? {
        val host = url.toHttpUrl().host
        return store[host]?.joinToString("; ")
    }

    override fun setCookie(url: String, cookie: String) {
        val host = url.toHttpUrl().host
        val nameValue = cookie.substringBefore(';')
        val name = nameValue.substringBefore('=')
        val list = store.getOrPut(host) { mutableListOf() }
        list.removeAll { it.substringBefore('=') == name }
        list.add(nameValue)
    }

    override fun flush() {
        flushCount++
    }
}

class AndroidCookieJarTest {

    @Test
    fun `saves response cookies and loads them for matching host`() {
        val store = FakeCookieStore()
        val jar = AndroidCookieJar(store)
        val url = "https://www.ptt.cc/bbs/Beauty/index.html".toHttpUrl()

        val cookie = Cookie.Builder()
            .name("over18")
            .value("1")
            .domain("www.ptt.cc")
            .build()

        jar.saveFromResponse(url, listOf(cookie))
        assertEquals(1, store.flushCount)

        val loaded = jar.loadForRequest(url)
        assertEquals(1, loaded.size)
        assertEquals("over18", loaded[0].name)
        assertEquals("1", loaded[0].value)
    }

    @Test
    fun `ignores empty or malformed cookie segments safely`() {
        val store = object : CookieStore {
            override fun getCookie(url: String): String = "valid=yes; ; broken_without_equals; =missing_name; second=ok"
            override fun setCookie(url: String, cookie: String) = Unit
            override fun flush() = Unit
        }
        val jar = AndroidCookieJar(store)
        val url = "https://example.com/test".toHttpUrl()

        val loaded = jar.loadForRequest(url)
        assertEquals(listOf("valid" to "yes", "second" to "ok"), loaded.map { it.name to it.value })
    }

    @Test
    fun `returns empty list when store has no cookies`() {
        val jar = AndroidCookieJar(FakeCookieStore())
        val loaded = jar.loadForRequest("https://example.com/".toHttpUrl())
        assertTrue(loaded.isEmpty())
    }
}
