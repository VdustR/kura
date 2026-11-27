package com.vdustr.kura.core.network

import android.content.Context
import android.webkit.WebSettings
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object KuraHttpClientFactory {

    const val KURA_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    @Volatile
    private var cachedUserAgent: String? = null

    /**
     * Resolves the device's real Chromium WebView User-Agent (stripping the `; wv)` marker)
     * so `User-Agent` matches the browser's `Sec-CH-UA` headers during Cloudflare verification.
     */
    fun resolveUserAgent(context: Context): String {
        cachedUserAgent?.let { return it }
        val resolved = runCatching {
            WebSettings.getDefaultUserAgent(context)
                .replace("; wv)", ")")
                .takeIf { it.isNotBlank() }
        }.getOrNull() ?: KURA_USER_AGENT
        cachedUserAgent = resolved
        return resolved
    }

    fun create(
        context: Context? = null,
        cookieJar: CookieJar = AndroidCookieJar(AndroidCookieStore()),
        rateLimiter: HostRateLimiter = HostRateLimiter(),
        userAgent: String = context?.let { resolveUserAgent(it) } ?: KURA_USER_AGENT,
    ): OkHttpClient {
        val userAgentInterceptor = Interceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", userAgent)
                .build()
            chain.proceed(request)
        }

        return OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .addInterceptor(userAgentInterceptor)
            .addInterceptor(RefererPolicyInterceptor())
            .addInterceptor(RateLimitInterceptor(rateLimiter))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
