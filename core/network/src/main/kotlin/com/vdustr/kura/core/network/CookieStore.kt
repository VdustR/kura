package com.vdustr.kura.core.network

import android.webkit.CookieManager

/**
 * Abstraction over [android.webkit.CookieManager] to allow pure-JVM unit testing
 * of [AndroidCookieJar] without Robolectric.
 */
interface CookieStore {
    fun getCookie(url: String): String?
    fun setCookie(url: String, cookie: String)
    fun flush()
}

class AndroidCookieStore(
    private val cookieManager: CookieManager = CookieManager.getInstance(),
) : CookieStore {

    init {
        cookieManager.setAcceptCookie(true)
    }

    override fun getCookie(url: String): String? = cookieManager.getCookie(url)

    override fun setCookie(url: String, cookie: String) {
        cookieManager.setCookie(url, cookie)
    }

    override fun flush() {
        cookieManager.flush()
    }
}
