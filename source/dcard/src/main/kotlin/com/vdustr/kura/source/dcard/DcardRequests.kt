package com.vdustr.kura.source.dcard

import com.vdustr.kura.core.network.DcardCooldown
import com.vdustr.kura.core.network.DcardRequestQueue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal class DcardRequests(
    private val load: suspend (String, String) -> WebViewFetchResult,
    private val cooldown: DcardCooldown = DcardCooldown(),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : WebViewJsonFetcher {
    private val queue = DcardRequestQueue<String, WebViewFetchResult>(cooldown, dispatcher)

    override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult =
        queue.run(apiUrl) { dispatch(pageUrl, apiUrl) }

    private suspend fun dispatch(pageUrl: String, apiUrl: String): WebViewFetchResult {
        cooldown.message()?.let { return WebViewFetchResult.HttpError(429, it) }
        val result = load(pageUrl, apiUrl)
        if (result !is WebViewFetchResult.HttpError || result.statusCode != 429) return result
        return WebViewFetchResult.HttpError(429, cooldown.record(result.retryAfter))
    }
}
