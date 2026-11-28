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

class AndroidCookieStore : CookieStore {
    private val sharedManager by lazy { CookieManager.getInstance().apply { setAcceptCookie(true) } }
    private val manager: CookieManager?
        get() = if (hasSystemWebView()) sharedManager else null

    override fun getCookie(url: String): String? = manager?.getCookie(url)

    override fun setCookie(url: String, cookie: String) {
        manager?.setCookie(url, cookie)
    }

    override fun flush() {
        manager?.flush()
    }
}
