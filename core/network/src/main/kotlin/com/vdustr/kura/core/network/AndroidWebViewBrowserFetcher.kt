package com.vdustr.kura.core.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.vdustr.kura.core.model.FetchFailure
import com.vdustr.kura.source.api.BrowserImageFetcher
import com.vdustr.kura.source.api.BrowserImageResult
import com.vdustr.kura.source.api.BrowserLink
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.BrowserPageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Unified Chromium WebView-backed page and image fetcher sharing [CookieManager],
 * `localStorage`, and real browser TLS/Sec-CH-UA fingerprints with [WebViewVerificationActivity].
 */
class AndroidWebViewBrowserFetcher(
    private val context: Context,
    private val dcardCooldown: DcardCooldown = DcardCooldown.from(context),
) : BrowserPageFetcher,
    BrowserImageFetcher {

    private val dcardImages = DcardRequestQueue<Pair<String, String?>, BrowserImageResult>(dcardCooldown)
    private val imageSemaphore = Semaphore(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun extractRenderedPage(url: String, maxWaitMs: Long, jkfImageCount: Int?): BrowserPageResult =
        withContext(Dispatchers.Main) {
            if (!hasSystemWebView()) return@withContext BrowserPageResult.Unavailable
            android.util.Log.d("KuraBrowserFetcher", "Starting page extraction (maxWaitMs=$maxWaitMs)")
            val result = withTimeoutOrNull(maxWaitMs + 10_000L) {
                suspendCancellableCoroutine { cont ->
                    val webView = createConfiguredWebView()
                    val finished = AtomicBoolean(false)
                    val pollingStarted = AtomicBoolean(false)
                    var pollingJob: kotlinx.coroutines.Job? = null

                    fun completeOnce(value: BrowserPageResult) {
                        if (finished.compareAndSet(false, true) && cont.isActive) {
                            pollingJob?.cancel()
                            mainHandler.post {
                                webView.stopLoading()
                                webView.destroy()
                            }
                            cont.resume(value)
                        }
                    }

                    fun startPolling(initialDelayMs: Long = 0L) {
                        if (!pollingStarted.compareAndSet(false, true)) return
                        pollingJob = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                            if (initialDelayMs > 0L) delay(initialDelayMs)
                            val gallery = jkfImageCount?.let(::GalleryProgress)
                            var lastCount = -1
                            var settledRounds = 0
                            val deadline = System.currentTimeMillis() + maxWaitMs

                            while (!finished.get() && System.currentTimeMillis() < deadline) {
                                val snapshotJson = evaluateDomSnapshot(webView, gallery != null)
                                if (snapshotJson != null) {
                                    val parsed = runCatching { JSONObject(snapshotJson) }.getOrNull()
                                    if (parsed != null) {
                                        val currentHref = parsed.optString("url", "")
                                        if (currentHref.isBlank() || currentHref == "about:blank") {
                                            delay(400L)
                                            continue
                                        }
                                        val isChallenge = parsed.optBoolean("isChallenge", false)
                                        val requiresLogin = parsed.optBoolean("requiresLogin", false)
                                        if (isChallenge || requiresLogin) {
                                            android.util.Log.d(
                                                "KuraBrowserFetcher",
                                                "Verification required: isChallenge=$isChallenge requiresLogin=$requiresLogin",
                                            )
                                            completeOnce(
                                                BrowserPageResult.VerificationRequired(
                                                    url = url,
                                                    reason = if (requiresLogin) {
                                                        "此文章需要透過內建瀏覽器登入或完成驗證後才能檢視圖片"
                                                    } else {
                                                        "偵測到 Cloudflare 或網站驗證頁，請先完成驗證"
                                                    },
                                                ),
                                            )
                                            return@launch
                                        }
                                        val imagesArray = parsed.optJSONArray("images")
                                        val images = buildList {
                                            for (i in 0 until (imagesArray?.length() ?: 0)) {
                                                imagesArray?.optString(i)?.takeIf { it.isNotBlank() }?.let(::add)
                                            }
                                        }
                                        val count = images.size
                                        if (count > 0 && count == lastCount) {
                                            settledRounds++
                                        } else {
                                            settledRounds = 0
                                        }
                                        lastCount = count
                                        val ready =
                                            parsed.optBoolean("boardReady") ||
                                                parsed.optBoolean("restricted") ||
                                                (gallery?.observe(images) ?: (count > 0 && settledRounds >= 1))
                                        if (gallery == null && !ready) {
                                            webView.evaluateJavascript("window.scrollBy(0, 800);", null)
                                        }
                                        if (ready) {
                                            val collected = gallery?.urls ?: images
                                            android.util.Log.d(
                                                "KuraBrowserFetcher",
                                                "Extracted ${collected.size} images",
                                            )
                                            completeOnce(
                                                BrowserPageResult.Success(
                                                    finalUrl = currentHref.ifBlank { url },
                                                    text = parsed.optString("text", ""),
                                                    imageUrls = collected,
                                                    links = parseLinks(parsed),
                                                    restricted = parsed.optBoolean("restricted"),
                                                ),
                                            )
                                            return@launch
                                        }
                                    }
                                }
                                delay(450L)
                            }
                            if (finished.get()) return@launch
                            // Final snapshot after deadline
                            val finalJson = evaluateDomSnapshot(webView, gallery != null)
                            val finalParsed = finalJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                            if (finalParsed?.optBoolean("isChallenge") == true ||
                                finalParsed?.optBoolean("requiresLogin") == true
                            ) {
                                completeOnce(BrowserPageResult.VerificationRequired(url, "請先在內建瀏覽器完成網站驗證"))
                                return@launch
                            }
                            val finalImagesArray = finalParsed?.optJSONArray("images")
                            val finalImages = buildList {
                                val len = finalImagesArray?.length() ?: 0
                                for (i in 0 until len) {
                                    finalImagesArray?.optString(i)?.takeIf { it.isNotBlank() }?.let(::add)
                                }
                            }
                            android.util.Log.d(
                                "KuraBrowserFetcher",
                                "Final snapshot: ${finalImages.size} images",
                            )
                            completeOnce(
                                BrowserPageResult.Success(
                                    finalUrl = finalParsed?.optString("url", url) ?: url,
                                    text = finalParsed?.optString("text", "").orEmpty(),
                                    imageUrls = gallery?.run {
                                        observe(finalImages)
                                        urls
                                    } ?: finalImages,
                                    links = parseLinks(finalParsed),
                                    restricted = finalParsed?.optBoolean("restricted") == true,
                                ),
                            )
                        }
                    }

                    webView.webViewClient = object : WebViewClient() {
                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: WebResourceResponse?,
                        ) {
                            val status = errorResponse?.statusCode ?: return
                            if (request?.isForMainFrame == true && status in setOf(401, 403, 503)) {
                                completeOnce(
                                    BrowserPageResult.VerificationRequired(
                                        url = url,
                                        reason = "網站回傳 HTTP $status，請透過內建瀏覽器完成驗證",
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
                                    BrowserPageResult.Error(
                                        error?.description?.toString() ?: "WebView load error",
                                    ),
                                )
                            }
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            android.util.Log.d("KuraBrowserFetcher", "Page finished loading")
                            startPolling(0L)
                        }
                    }

                    cont.invokeOnCancellation {
                        if (finished.compareAndSet(false, true)) {
                            pollingJob?.cancel()
                            mainHandler.post {
                                webView.stopLoading()
                                webView.destroy()
                            }
                        }
                    }
                    webView.loadUrl(url)
                    startPolling(initialDelayMs = 1_500L)
                }
            }
            if (result == null) {
                android.util.Log.d("KuraBrowserFetcher", "Page extraction timed out")
            }
            result ?: BrowserPageResult.Error("WebView 載入文章頁面逾時")
        }

    override suspend fun fetchImageBytes(url: String, refererUrl: String?): BrowserImageResult {
        if (DcardCooldown.appliesTo(refererUrl) || DcardCooldown.appliesTo(url)) {
            return dcardImages.run(url to refererUrl) { loadImage(url, refererUrl, dcardCooldown) }
        }
        return loadImage(url, refererUrl, null)
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private suspend fun loadImage(url: String, refererUrl: String?, cooldown: DcardCooldown?): BrowserImageResult =
        imageSemaphore.withPermit {
            withContext(Dispatchers.Main) {
                if (!hasSystemWebView()) {
                    return@withContext BrowserImageResult.Error(
                        FetchFailure.WebViewUnavailable.MESSAGE,
                    )
                }
                cooldown?.message()?.let { return@withContext BrowserImageResult.Error(it) }
                val result = withTimeoutOrNull(18_000L) {
                    suspendCancellableCoroutine { cont ->
                        val webView = createConfiguredWebView()
                        val finished = AtomicBoolean(false)
                        val fetchInjected = AtomicBoolean(false)

                        fun completeOnce(value: BrowserImageResult) {
                            if (finished.compareAndSet(false, true) && cont.isActive) {
                                mainHandler.post {
                                    webView.stopLoading()
                                    webView.destroy()
                                }
                                cont.resume(value)
                            }
                        }

                        val bridge = object {
                            @JavascriptInterface
                            fun onImageData(dataUrl: String?, error: String?) {
                                if (!error.isNullOrBlank() || dataUrl.isNullOrBlank()) {
                                    completeOnce(BrowserImageResult.Error(error ?: "Empty image data"))
                                    return
                                }
                                val commaIdx = dataUrl.indexOf(',')
                                if (commaIdx <= 0) {
                                    completeOnce(BrowserImageResult.Error("Invalid data URL"))
                                    return
                                }
                                val header = dataUrl.substring(0, commaIdx)
                                val mimeType = header
                                    .removePrefix("data:")
                                    .substringBefore(';')
                                    .takeIf { it.startsWith("image/") }
                                val base64Part = dataUrl.substring(commaIdx + 1)
                                val bytes = runCatching {
                                    Base64.decode(base64Part, Base64.DEFAULT)
                                }.getOrNull()

                                if (bytes == null || bytes.isEmpty()) {
                                    completeOnce(BrowserImageResult.Error("Failed to decode image bytes"))
                                } else {
                                    completeOnce(BrowserImageResult.Success(bytes, mimeType))
                                }
                            }
                        }

                        webView.addJavascriptInterface(bridge, "KuraImgBridge")
                        webView.webViewClient = object : WebViewClient() {
                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?,
                            ) {
                                if (cooldown != null &&
                                    errorResponse?.statusCode == 429 &&
                                    (request?.isForMainFrame == true || request?.url?.toString() == view?.url)
                                ) {
                                    val retry = errorResponse.responseHeaders?.entries?.firstOrNull {
                                        it.key.equals("Retry-After", true)
                                    }?.value
                                    completeOnce(BrowserImageResult.Error(cooldown.record(retry)))
                                    return
                                }
                                if (request?.isForMainFrame == true) {
                                    val status = errorResponse?.statusCode ?: 0
                                    completeOnce(BrowserImageResult.Error("Image HTTP $status"))
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true) {
                                    completeOnce(
                                        BrowserImageResult.Error(
                                            error?.description?.toString() ?: "Image load error",
                                        ),
                                    )
                                }
                            }

                            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                if (finished.get() || !fetchInjected.compareAndSet(false, true)) return
                                cooldown?.message()?.let {
                                    completeOnce(BrowserImageResult.Error(it))
                                    return
                                }
                                val js = """
                                (async function() {
                                  try {
                                    const res = await fetch(location.href, { credentials: 'include' });
                                    if (!res.ok) {
                                      KuraImgBridge.onImageData(null, 'HTTP ' + res.status);
                                      return;
                                    }
                                    const blob = await res.blob();
                                    const reader = new FileReader();
                                    reader.onloadend = function() {
                                      KuraImgBridge.onImageData(reader.result, null);
                                    };
                                    reader.onerror = function() {
                                      KuraImgBridge.onImageData(null, 'FileReader error');
                                    };
                                    reader.readAsDataURL(blob);
                                  } catch (e) {
                                    KuraImgBridge.onImageData(null, String(e));
                                  }
                                })();
                                """.trimIndent()
                                webView.evaluateJavascript(js, null)
                            }
                        }

                        cont.invokeOnCancellation {
                            if (finished.compareAndSet(false, true)) {
                                mainHandler.post {
                                    webView.stopLoading()
                                    webView.destroy()
                                }
                            }
                        }

                        val headers = if (!refererUrl.isNullOrBlank()) {
                            mapOf("Referer" to refererUrl)
                        } else {
                            emptyMap()
                        }
                        webView.loadUrl(url, headers)
                    }
                }
                result ?: BrowserImageResult.Error("WebView 圖片載入逾時")
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(): WebView = WebView(context.applicationContext).apply {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, true)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadsImagesAutomatically = true
        settings.userAgentString = KuraHttpClientFactory.resolveUserAgent(context)
        val widthSpec = android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY)
        val heightSpec = android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        measure(widthSpec, heightSpec)
        layout(0, 0, 1080, 2400)
    }

    private val galleryScript by lazy {
        context.resources.openRawResource(com.vdustr.kura.core.network.R.raw.jkf_gallery).bufferedReader().use {
            it.readText()
        }
    }

    private suspend fun evaluateDomSnapshot(webView: WebView, countedGallery: Boolean): String? =
        suspendCancellableCoroutine { cont ->
            val js = if (countedGallery) {
                galleryScript
            } else {
                """
                (function() {
                  const title = document.title || '';
                  const bodyText = document.body ? (document.body.innerText || '') : '';
                  const isChallenge =
                    title.includes('Just a moment') ||
                    !!document.querySelector('iframe[src*="challenges.cloudflare.com"], .cf-turnstile') ||
                    bodyText.includes('確認您的連線是安全的');
                  if (location.hostname === 'www.v2ph.com' && location.pathname.startsWith('/album/')) {
                    const images = Array.from(document.querySelectorAll('.photos-list img.album-photo'))
                      .filter(img => !img.closest('[hidden], [aria-hidden="true"]'))
                      .map(img => img.currentSrc || img.src)
                      .filter(url => url.startsWith('https://'));
                    const restricted = !images.length && !!document.querySelector('a[href*="from=album_vip"]');
                    const links = Array.from(document.querySelectorAll('.pagination a[href]'))
                      .filter(a => !a.closest('.disabled, [aria-disabled="true"]'))
                      .map(a => ({url: a.href, text: [a.innerText, a.title, a.getAttribute('aria-label')].filter(Boolean).join(' ')}));
                    return JSON.stringify({url: location.href, isChallenge, restricted, images, links,
                      text: document.querySelector('h1')?.innerText || ''});
                  }
                  if (location.hostname === 'www.v2ph.com' &&
                      (location.pathname.startsWith('/category/') || location.pathname.startsWith('/country/'))) {
                    const links = [];
                    for (const card of document.querySelectorAll('.card')) {
                      const anchors = Array.from(card.querySelectorAll('a[href^="/album/"]'));
                      const title = anchors.find(a => a.textContent.trim());
                      if (!title) continue;
                      const img = anchors.find(a => a.href === title.href && a.querySelector('img'))?.querySelector('img');
                      const badge = card.querySelector('.album-photos .badge')?.textContent.trim();
                      const count = /^([0-9]+)P$/i.exec(badge || '');
                      links.push({url: title.href, text: title.textContent.trim(),
                        imageUrl: img?.getAttribute('data-src') || img?.currentSrc || img?.src || '',
                        imageCount: count ? Number(count[1]) : null});
                    }
                    const ready = links.length > 0 && document.readyState !== 'loading';
                    for (const a of document.querySelectorAll('.pagination a[href]')) {
                      links.push({url: a.href, text: a.textContent.trim()});
                    }
                    return JSON.stringify({url: location.href, boardReady: ready, isChallenge, images: [], links});
                  }
                  const blockedHints = [
                    'avatar', 'icon', 'logo', 'emoji', 'badge', 'banner', 'ads',
                    'button', 'loading', 'spinner', 'checkin', 'signin', 'sign-in',
                    'jkforum.net/images/', '/_nuxt/', '.svg', 'default-image', 'error-image'
                  ];
                  const isUiChrome = (el) => {
                    let cur = el;
                    while (cur && cur.nodeType === 1) {
                      const tag = cur.tagName.toLowerCase();
                      if (tag === 'header' || tag === 'footer' || tag === 'nav' || tag === 'aside') {
                        return true;
                      }
                      const style = window.getComputedStyle(cur);
                      if (style && (style.position === 'fixed' || style.position === 'sticky')) {
                        return true;
                      }
                      cur = cur.parentElement;
                    }
                    return false;
                  };
                  const urls = [];
                  const seen = new Set();
                  const addCandidate = (raw, el, w, h) => {
                    if (!raw) return;
                    const trimmed = raw.trim();
                    if (!trimmed.startsWith('http://') && !trimmed.startsWith('https://')) return;
                    const lower = trimmed.toLowerCase();
                    if (blockedHints.some(h => lower.includes(h))) return;
                    if (isUiChrome(el)) return;
                    const looksLikeContentCdn =
                      lower.includes('/attachment/') ||
                      lower.includes('mymyatt') ||
                      lower.includes('mymypic') ||
                      lower.includes('imgur') ||
                      lower.includes('meee') ||
                      lower.includes('mopix') ||
                      lower.includes('twimg') ||
                      lower.includes('dcard');
                    if (w >= 180 || h >= 180 || (w === 0 && looksLikeContentCdn)) {
                      if (!seen.has(trimmed)) {
                        seen.add(trimmed);
                        urls.push(trimmed);
                      }
                    }
                  };
                  const imgs = Array.from(document.querySelectorAll('img'));
                  for (const img of imgs) {
                    const w = img.naturalWidth || 0;
                    const h = img.naturalHeight || 0;
                    const raw = img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || img.getAttribute('data-original') || '';
                    addCandidate(raw, img, w, h);
                  }
                  const sources = Array.from(document.querySelectorAll('picture source'));
                  for (const srcEl of sources) {
                    const srcset = srcEl.getAttribute('srcset') || '';
                    const firstUrl = srcset.split(',')[0].trim().split(' ')[0];
                    addCandidate(firstUrl, srcEl, 0, 0);
                  }
                  const hasCdnImages = urls.some(u => /\/attachment\/|mymyatt|mymypic|imgur|meee|mopix|twimg|dcard/i.test(u));
                  const requiresLogin = !hasCdnImages && (bodyText.includes('年滿18歲') || bodyText.includes('沒有權限'));
                  const links = [];
                  const seenLinks = new Set();
                  const anchors = Array.from(document.querySelectorAll('a[href]'));
                  for (const a of anchors) {
                    if (isUiChrome(a)) continue;
                    const href = (a.href || '').trim();
                    if (!href.startsWith('http://') && !href.startsWith('https://')) continue;
                    if (seenLinks.has(href)) continue;
                    const img = a.querySelector('img');
                    const imgSrc = img ? (img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || img.getAttribute('data-original') || '').trim() : '';
                    const label = (a.innerText || (img ? img.getAttribute('alt') : '') || '').trim();
                    if (!imgSrc && !label) continue;
                    seenLinks.add(href);
                    const badge = location.hostname === 'www.v2ph.com' && a.pathname.startsWith('/album/')
                      ? a.closest('.card')?.querySelector('.album-photos .badge')?.textContent.trim() : '';
                    const count = /^([0-9]+)P$/i.exec(badge || '');
                    links.push({ url: href, text: label.slice(0, 200), imageUrl: imgSrc,
                      imageCount: count ? Number(count[1]) : null });
                  }
                  return JSON.stringify({
                    url: location.href,
                    isChallenge: isChallenge,
                    requiresLogin: requiresLogin,
                    text: bodyText.slice(0, 2000),
                    images: urls,
                    links: links.slice(0, 120)
                  });
                })();
                """.trimIndent()
            }
            webView.evaluateJavascript(js) { raw ->
                val unquoted = if (raw != null && raw != "null") {
                    runCatching { JSONArray("[$raw]").getString(0) }.getOrNull()
                } else {
                    null
                }
                if (cont.isActive) cont.resume(unquoted)
            }
        }

    private fun parseLinks(parsed: JSONObject?): List<BrowserLink> {
        val arr = parsed?.optJSONArray("links") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").trim()
                if (url.isBlank()) continue
                add(
                    BrowserLink(
                        url = url,
                        text = obj.optString("text").trim(),
                        imageUrl = obj.optString("imageUrl").trim().takeIf { it.isNotBlank() },
                        imageCount = obj.optInt("imageCount", -1).takeIf { it >= 0 },
                    ),
                )
            }
        }
    }
}
