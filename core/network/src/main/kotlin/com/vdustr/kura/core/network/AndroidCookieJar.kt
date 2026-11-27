package com.vdustr.kura.core.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * OkHttp [CookieJar] backed by [CookieStore] (and in production, [android.webkit.CookieManager])
 * so OkHttp and the in-app WebView share cookies such as `over18=1` and `cf_clearance`.
 */
class AndroidCookieJar(
    private val cookieStore: CookieStore,
) : CookieJar {

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val urlString = url.toString()
        for (cookie in cookies) {
            cookieStore.setCookie(urlString, cookie.toString())
        }
        cookieStore.flush()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val rawCookieHeader = cookieStore.getCookie(url.toString()) ?: return emptyList()
        if (rawCookieHeader.isBlank()) return emptyList()

        return rawCookieHeader.split(';')
            .mapNotNull { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex <= 0) return@mapNotNull null
                val name = trimmed.substring(0, eqIndex).trim()
                val value = trimmed.substring(eqIndex + 1).trim()
                if (name.isEmpty()) return@mapNotNull null
                runCatching {
                    Cookie.Builder()
                        .name(name)
                        .value(value)
                        .domain(url.host)
                        .build()
                }.getOrNull()
            }
    }
}
