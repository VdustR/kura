package com.vdustr.kura.core.network

import android.content.Context
import android.webkit.WebSettings
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

interface BrowserPreferenceOwner {
    val browserPreferenceName: String
}

object KuraHttpClientFactory {

    const val KURA_USER_AGENT = "Kura/Android"

    @Volatile
    private var defaultUserAgent: String? = null

    private fun preferences(context: Context) = context.getSharedPreferences(
        (context.applicationContext as? BrowserPreferenceOwner)?.browserPreferenceName ?: "browser",
        Context.MODE_PRIVATE,
    )

    fun customUserAgent(context: Context): String = preferences(context).getString("userAgent", "").orEmpty()

    fun validUserAgent(value: String): Boolean = value.length <= 512 && value.all { it.code in 32..126 }

    fun setCustomUserAgent(context: Context, value: String) {
        require(validUserAgent(value))
        preferences(context).edit().putString("userAgent", value.trim()).apply()
    }

    fun resolveUserAgent(context: Context): String {
        customUserAgent(context).takeIf { it.isNotEmpty() }?.let { return it }
        defaultUserAgent?.let { return it }
        return runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.also { defaultUserAgent = it } ?: KURA_USER_AGENT
    }

    fun create(
        context: Context? = null,
        cookieJar: CookieJar = AndroidCookieJar(AndroidCookieStore()),
        rateLimiter: HostRateLimiter = HostRateLimiter(),
        userAgent: String? = null,
    ): OkHttpClient {
        val requestHeaders = Interceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", userAgent ?: context?.let(::resolveUserAgent) ?: KURA_USER_AGENT)
                .apply {
                    val url = chain.request().url
                    val isFourKhdImage = url.host == "i0.wp.com" && url.encodedPath.startsWith("/pic.4khd.com/")
                    if (isFourKhdImage && chain.request().header("Accept") == null) {
                        header("Accept", "image/webp,image/jpeg,image/png,image/*;q=0.8")
                    }
                    if (chain.request().header("Accept-Language") == null) {
                        header("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
                    }
                }
                .build()
            chain.proceed(request)
        }

        return OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .addInterceptor(requestHeaders)
            .addInterceptor(RefererPolicyInterceptor())
            .addInterceptor(RateLimitInterceptor(rateLimiter))
            .callTimeout(90, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
