package com.vdustr.kura.core.network

import com.vdustr.kura.core.model.RefererPolicy
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Enforces host-specific Referer policies:
 * - Always strips `Referer` for `imgur.com` and `*.imgur.com` (verified in docs/evidence/source-probes.md).
 * - Honors internal `X-Kura-Referer-Policy` and `X-Kura-Source-Origin` headers for callers like Coil,
 *   removing internal `X-Kura-*` headers before the request leaves the client.
 */
class RefererPolicyInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val host = original.url.host.lowercase()
        val policyHeader = original.header(HEADER_REFERER_POLICY)
        val sourceOrigin = original.header(HEADER_SOURCE_ORIGIN)

        val builder = original.newBuilder()
            .removeHeader(HEADER_REFERER_POLICY)
            .removeHeader(HEADER_SOURCE_ORIGIN)

        if (isImgurHost(host)) {
            builder.removeHeader("Referer")
        } else {
            when (policyHeader) {
                RefererPolicy.NONE.name -> builder.removeHeader("Referer")
                RefererPolicy.SOURCE_ORIGIN.name -> {
                    if (!sourceOrigin.isNullOrBlank()) {
                        builder.header("Referer", sourceOrigin)
                    }
                }
            }
        }

        return chain.proceed(builder.build())
    }

    companion object {
        const val HEADER_REFERER_POLICY = "X-Kura-Referer-Policy"
        const val HEADER_SOURCE_ORIGIN = "X-Kura-Source-Origin"

        internal fun isImgurHost(host: String): Boolean {
            val lower = host.lowercase()
            return lower == "imgur.com" || lower.endsWith(".imgur.com")
        }
    }
}
