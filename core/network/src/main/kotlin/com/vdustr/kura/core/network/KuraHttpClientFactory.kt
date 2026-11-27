package com.vdustr.kura.core.network

import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object KuraHttpClientFactory {

    const val KURA_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun create(
        cookieJar: CookieJar = AndroidCookieJar(AndroidCookieStore()),
        rateLimiter: HostRateLimiter = HostRateLimiter(),
        userAgent: String = KURA_USER_AGENT,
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
