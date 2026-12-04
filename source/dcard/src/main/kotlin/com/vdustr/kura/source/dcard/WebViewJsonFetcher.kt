package com.vdustr.kura.source.dcard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.vdustr.kura.core.network.DcardCooldown
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.network.hasSystemWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

sealed interface WebViewFetchResult {
    data object Unavailable : WebViewFetchResult

    data class Success(val body: String) : WebViewFetchResult
    data class VerificationRequired(val statusCode: Int, val reason: String) : WebViewFetchResult
    data class HttpError(val statusCode: Int, val message: String, val retryAfter: String? = null) : WebViewFetchResult
    data class NetworkError(val message: String) : WebViewFetchResult
}

interface WebViewJsonFetcher {
    suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult
}

/** Reads one JSON document per request using the user's system WebView session. */
class AndroidWebViewJsonFetcher(private val context: Context, cooldown: DcardCooldown = DcardCooldown.from(context)) :
    WebViewJsonFetcher {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val requests = DcardRequests({ _, apiUrl -> readDocument(apiUrl) }, cooldown)

    override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult =
        requests.fetchJson(pageUrl, apiUrl)

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun readDocument(apiUrl: String): WebViewFetchResult = withContext(Dispatchers.Main) {
        if (!hasSystemWebView()) return@withContext WebViewFetchResult.Unavailable
        withTimeoutOrNull(18_000L) {
            suspendCancellableCoroutine { cont ->
                val view = WebView(context.applicationContext)
                val finished = AtomicBoolean(false)
                fun finish(result: WebViewFetchResult) {
                    if (finished.compareAndSet(false, true)) {
                        mainHandler.post { view.destroy() }
                        if (cont.isActive) cont.resume(result)
                    }
                }

                CookieManager.getInstance().setAcceptCookie(true)
                view.settings.javaScriptEnabled = true
                view.settings.domStorageEnabled = true
                view.settings.userAgentString = KuraHttpClientFactory.resolveUserAgent(context)
                view.webViewClient = object : WebViewClient() {
                    private var verification: WebViewFetchResult.VerificationRequired? = null
                    private var retryAfter: String? = null

                    override fun onReceivedHttpError(
                        view: WebView,
                        request: WebResourceRequest,
                        response: WebResourceResponse,
                    ) {
                        if (!request.isForMainFrame) return
                        val status = response.statusCode
                        retryAfter = response.responseHeaders?.entries?.firstOrNull {
                            it.key.equals("Retry-After", true)
                        }?.value
                        when (status) {
                            401, 403, 503 -> verification = WebViewFetchResult.VerificationRequired(status, "網站需要驗證")
                            else -> finish(WebViewFetchResult.HttpError(status, "Dcard HTTP $status", retryAfter))
                        }
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) {
                            finish(
                                WebViewFetchResult.NetworkError(error.description.toString()),
                            )
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (finished.get()) return
                        DcardCooldown.checkErrorDocument(view) { limited ->
                            if (finished.get() || view.url != url) return@checkErrorDocument
                            when {
                                limited -> finish(WebViewFetchResult.HttpError(429, "Dcard 限流", retryAfter))
                                verification != null -> finish(requireNotNull(verification))
                                url != apiUrl -> finish(WebViewFetchResult.VerificationRequired(0, "網站要求驗證或登入"))
                                else -> readJson(view)
                            }
                        }
                    }

                    private fun readJson(view: WebView) {
                        val readBody = "document.querySelector('body > pre')?.textContent || document.body.innerText"
                        view.evaluateJavascript(readBody) { raw ->
                            val body = runCatching {
                                JSONTokener(raw).nextValue() as? String
                            }.getOrNull()?.trimStart().orEmpty()
                            if (body.startsWith('[') || body.startsWith('{')) {
                                finish(WebViewFetchResult.Success(body))
                            } else {
                                finish(WebViewFetchResult.VerificationRequired(0, "網站未傳回 JSON，請使用內建瀏覽器確認"))
                            }
                        }
                    }
                }
                cont.invokeOnCancellation {
                    if (finished.compareAndSet(false, true)) mainHandler.post { view.destroy() }
                }
                view.loadUrl(apiUrl)
            }
        } ?: WebViewFetchResult.NetworkError("Dcard 載入逾時")
    }
}
