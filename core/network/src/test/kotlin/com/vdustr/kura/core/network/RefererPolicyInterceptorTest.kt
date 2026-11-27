package com.vdustr.kura.core.network

import com.vdustr.kura.core.model.RefererPolicy
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class RefererPolicyInterceptorTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .addInterceptor(RefererPolicyInterceptor())
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `strips internal headers and respects SOURCE_ORIGIN for non-imgur hosts`() {
        server.enqueue(MockResponse().setResponseCode(200))

        val req = Request.Builder()
            .url(server.url("/image.jpg"))
            .header(RefererPolicyInterceptor.HEADER_REFERER_POLICY, RefererPolicy.SOURCE_ORIGIN.name)
            .header(RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN, "https://jkforum.net/")
            .build()

        client.newCall(req).execute().close()

        val recorded = server.takeRequest()
        assertEquals("https://jkforum.net/", recorded.getHeader("Referer"))
        assertNull(recorded.getHeader(RefererPolicyInterceptor.HEADER_REFERER_POLICY))
        assertNull(recorded.getHeader(RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN))
    }

    @Test
    fun `removes referer when policy is NONE`() {
        server.enqueue(MockResponse().setResponseCode(200))

        val req = Request.Builder()
            .url(server.url("/image.jpg"))
            .header("Referer", "https://www.ptt.cc/")
            .header(RefererPolicyInterceptor.HEADER_REFERER_POLICY, RefererPolicy.NONE.name)
            .build()

        client.newCall(req).execute().close()

        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Referer"))
    }

    @Test
    fun `identifies imgur hosts for unconditional referer stripping`() {
        assertEquals(true, RefererPolicyInterceptor.isImgurHost("imgur.com"))
        assertEquals(true, RefererPolicyInterceptor.isImgurHost("i.imgur.com"))
        assertEquals(true, RefererPolicyInterceptor.isImgurHost("I.IMGUR.COM"))
        assertEquals(false, RefererPolicyInterceptor.isImgurHost("i.meee.com.tw"))
        assertEquals(false, RefererPolicyInterceptor.isImgurHost("notimgur.com"))
    }
}
