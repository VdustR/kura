package com.vdustr.kura.core.network

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.vdustr.kura.core.model.FetchFailure
import kotlinx.coroutines.delay

data class WebViewVerificationRequest(
    val url: String,
    val siteName: String,
    val reason: String,
    val browseOnly: Boolean = false,
)

class WebViewVerificationContract : ActivityResultContract<WebViewVerificationRequest, Boolean>() {
    override fun createIntent(context: Context, input: WebViewVerificationRequest): Intent =
        Intent(context, WebViewVerificationActivity::class.java).apply {
            putExtra(EXTRA_BROWSE_ONLY, input.browseOnly)
            putExtra(EXTRA_URL, input.url)
            putExtra(EXTRA_SITE_NAME, input.siteName)
            putExtra(EXTRA_REASON, input.reason)
        }

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = resultCode == Activity.RESULT_OK

    companion object {
        const val EXTRA_BROWSE_ONLY = "browse_only"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_SITE_NAME = "extra_site_name"
        const val EXTRA_REASON = "extra_reason"
    }
}

private val VerificationDarkScheme = darkColorScheme(
    primary = Color(0xFF7AA2F7),
    background = Color(0xFF0B0C0E),
    surface = Color(0xFF14161A),
    onBackground = Color(0xFFF2F4F8),
    onSurface = Color(0xFFF2F4F8),
    onSurfaceVariant = Color(0xFF9AA3B2),
)

/**
 * In-app WebView for user-driven verification (18+ age gates, Cloudflare clearance, or manual login).
 * Shares [CookieManager] with [AndroidCookieJar]; never automates credentials or bypasses checks.
 */
class WebViewVerificationActivity : ComponentActivity() {

    private var webViewRef: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!hasSystemWebView()) {
            Toast.makeText(this, FetchFailure.WebViewUnavailable.MESSAGE, Toast.LENGTH_LONG).show()
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val initialUrl = intent.getStringExtra(WebViewVerificationContract.EXTRA_URL).orEmpty()
        val siteName = intent.getStringExtra(WebViewVerificationContract.EXTRA_SITE_NAME) ?: "網站驗證"
        val reason = intent.getStringExtra(WebViewVerificationContract.EXTRA_REASON)
            ?: "請在瀏覽器中完成驗證後點擊「完成驗證」"

        setContent {
            MaterialTheme(colorScheme = VerificationDarkScheme) {
                VerificationScreen(
                    initialUrl = initialUrl,
                    cooldown = DcardCooldown.from(this),
                    siteName = siteName,
                    reason = reason,
                    browseOnly = intent.getBooleanExtra(WebViewVerificationContract.EXTRA_BROWSE_ONLY, false),
                    onWebViewCreated = { webViewRef = it },
                    onReload = { webViewRef?.reload() },
                    onCancel = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                    onComplete = {
                        CookieManager.getInstance().flush()
                        setResult(RESULT_OK)
                        finish()
                    },
                )
            }
        }
    }

    override fun onPause() {
        if (webViewRef != null) CookieManager.getInstance().flush()
        super.onPause()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VerificationScreen(
    initialUrl: String,
    cooldown: DcardCooldown,
    siteName: String,
    reason: String,
    browseOnly: Boolean,
    onWebViewCreated: (WebView?) -> Unit,
    onReload: () -> Unit,
    onCancel: () -> Unit,
    onComplete: () -> Unit,
) {
    var isLoading by remember { mutableStateOf(true) }
    var currentUrl by rememberSaveable { mutableStateOf(initialUrl) }
    var limited by rememberSaveable {
        mutableStateOf(DcardCooldown.appliesTo(initialUrl) && cooldown.message() != null)
    }
    var progress by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (limited) {
            val remaining by produceState(cooldown.message()) {
                while (value != null) {
                    delay(1_000)
                    value = cooldown.message()
                }
            }
            Column(modifier = Modifier.statusBarsPadding().padding(16.dp)) {
                Text(remaining ?: "可以重新開啟 Dcard 了。")
                Row {
                    TextButton(onClick = onCancel) { Text("關閉") }
                    TextButton(enabled = remaining == null, onClick = { limited = false }) { Text("重試") }
                }
            }
            return@Column
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onCancel) {
                        Text(if (browseOnly) "關閉" else "取消")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = siteName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!browseOnly) {
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = {
                        limited = DcardCooldown.appliesTo(currentUrl) && cooldown.message() != null
                        if (!limited) onReload()
                    }) {
                        Text("重整")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (!browseOnly) {
                        Button(
                            onClick = {
                                limited = DcardCooldown.appliesTo(currentUrl) && cooldown.message() != null
                                if (!limited) onComplete()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            Text("完成驗證")
                        }
                    }
                }

                val context = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = {
                    val uri = android.net.Uri.parse(currentUrl)
                    if (uri.scheme == "https" || uri.scheme == "http") {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        } catch (_: android.content.ActivityNotFoundException) {
                            Toast.makeText(context, "找不到可開啟網頁的瀏覽器", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("用系統瀏覽器開啟") }
                Text(
                    text = currentUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        if (isLoading && progress < 100) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            onRelease = {
                onWebViewCreated(null)
                it.destroy()
            },
            factory = { context ->
                WebView(context).apply {
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)

                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.userAgentString = KuraHttpClientFactory.resolveUserAgent(context)
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true

                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                            isLoading = newProgress < 100
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        private var retryAfter: String? = null
                        private var errorUrl: String? = null

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val scheme = request?.url?.scheme?.lowercase()
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            response: WebResourceResponse,
                        ) {
                            val url = request.url.toString()
                            if (!request.isForMainFrame || !DcardCooldown.appliesTo(url)) return
                            errorUrl = url
                            retryAfter =
                                response.responseHeaders?.entries?.firstOrNull {
                                    it.key.equals("Retry-After", true)
                                }?.value
                            if (response.statusCode == 429) {
                                currentUrl = url
                                cooldown.record(retryAfter)
                                limited = true
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (url != null) {
                                currentUrl = url
                                if (view != null && !limited && DcardCooldown.appliesTo(url)) {
                                    DcardCooldown.checkErrorDocument(view) { isLimitDocument ->
                                        if (isLimitDocument &&
                                            view.url == url &&
                                            !limited
                                        ) {
                                            cooldown.record(retryAfter.takeIf { url == errorUrl })
                                            limited = true
                                        }
                                    }
                                }
                            }
                            isLoading = false
                            CookieManager.getInstance().flush()
                        }
                    }

                    onWebViewCreated(this)
                    if (currentUrl.isNotBlank()) {
                        loadUrl(currentUrl)
                    }
                }
            },
        )
    }
}
