package com.vdustr.kura.source.dcard

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.network.hasSystemWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

sealed interface WebViewFetchResult {
    data object Unavailable : WebViewFetchResult

    data class Success(val body: String) : WebViewFetchResult
    data class VerificationRequired(val statusCode: Int, val reason: String) : WebViewFetchResult
    data class HttpError(val statusCode: Int, val message: String) : WebViewFetchResult
    data class NetworkError(val message: String) : WebViewFetchResult
}

interface WebViewJsonFetcher {
    suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult
}

/**
 * Executes same-origin `fetch()` inside an in-app [WebView] sharing [CookieManager] and
 * Android Chrome TLS fingerprint. Never bypasses Cloudflare/Turnstile; any 403 or challenge
 * surfaces [WebViewFetchResult.VerificationRequired] so the user can verify interactively.
 */
class AndroidWebViewJsonFetcher(private val context: Context) : WebViewJsonFetcher {

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override suspend fun fetchJson(pageUrl: String, apiUrl: String): WebViewFetchResult {
        return withContext(Dispatchers.Main) {
            if (!hasSystemWebView()) return@withContext WebViewFetchResult.Unavailable
            val result = withTimeoutOrNull(18_000L) {
                suspendCancellableCoroutine { cont ->
                    val webView = WebView(context.applicationContext)
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(webView, true)

                    webView.settings.javaScriptEnabled = true
                    webView.settings.domStorageEnabled = true
                    webView.settings.userAgentString = KuraHttpClientFactory.resolveUserAgent(context)

                    val finished = AtomicBoolean(false)
                    val fetchInjected = AtomicBoolean(false)
                    fun completeOnce(value: WebViewFetchResult) {
                        if (finished.compareAndSet(false, true) && cont.isActive) {
                            webView.post { webView.destroy() }
                            cont.resume(value)
                        }
                    }

                    val bridge = object {
                        @JavascriptInterface
                        fun onResult(rawJson: String) {
                            val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
                            if (parsed == null) {
                                completeOnce(WebViewFetchResult.NetworkError("Invalid bridge payload"))
                                return
                            }
                            val status = parsed.optInt("status", 0)
                            val body = parsed.optString("body", "")
                            val error = parsed.optString("error", "")
                            when {
                                error.isNotEmpty() -> completeOnce(WebViewFetchResult.NetworkError(error))
                                status == 403 || status == 401 -> completeOnce(
                                    WebViewFetchResult.VerificationRequired(
                                        statusCode = status,
                                        reason = "Cloudflare 驗證尚未完成 (HTTP $status)",
                                    ),
                                )
                                status !in 200..299 -> completeOnce(
                                    WebViewFetchResult.HttpError(status, "Dcard HTTP $status"),
                                )
                                !body.trimStart().startsWith("{") && !body.trimStart().startsWith("[") -> {
                                    completeOnce(
                                        WebViewFetchResult.VerificationRequired(
                                            statusCode = status,
                                            reason = "網站回傳驗證頁面，請使用內建瀏覽器確認",
                                        ),
                                    )
                                }
                                else -> completeOnce(WebViewFetchResult.Success(body))
                            }
                        }
                    }

                    webView.addJavascriptInterface(bridge, "KuraBridge")
                    webView.webViewClient = object : WebViewClient() {
                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: WebResourceResponse?,
                        ) {
                            val status = errorResponse?.statusCode ?: return
                            if (request?.isForMainFrame == true && status in setOf(401, 403, 503)) {
                                completeOnce(
                                    WebViewFetchResult.VerificationRequired(
                                        statusCode = status,
                                        reason = "偵測到網站驗證需求 (HTTP $status)",
                                    ),
                                )
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                completeOnce(
                                    WebViewFetchResult.NetworkError(
                                        error?.description?.toString() ?: "WebView error",
                                    ),
                                )
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!fetchInjected.compareAndSet(false, true)) return
                            val escapedApi = JSONObject.quote(apiUrl)
                            val js = """
                                (async function() {
                                  try {
                                    const res = await fetch($escapedApi, { credentials: 'include' });
                                    const text = await res.text();
                                    KuraBridge.onResult(JSON.stringify({ status: res.status, body: text }));
                                  } catch (e) {
                                    KuraBridge.onResult(JSON.stringify({ status: 0, error: String(e) }));
                                  }
                                })();
                            """.trimIndent()
                            webView.evaluateJavascript(js, null)
                        }
                    }

                    cont.invokeOnCancellation {
                        if (finished.compareAndSet(false, true)) {
                            webView.post { webView.destroy() }
                        }
                    }
                    webView.loadUrl(pageUrl)
                }
            }
            result ?: WebViewFetchResult.VerificationRequired(
                statusCode = 403,
                reason = "Dcard 載入逾時，請先透過內建瀏覽器完成驗證",
            )
        }
    }
}
