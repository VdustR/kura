package com.vdustr.kura.core.network

import android.content.Context
import android.webkit.WebView
import com.vdustr.kura.source.api.RetryAfterCooldown
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class DcardCooldown(
    initialDeadline: Long = 0,
    saveDeadline: (Long) -> Unit = {},
    now: () -> Long = System::currentTimeMillis,
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000 },
) : RetryAfterCooldown("Dcard", initialDeadline, saveDeadline, now) {
    private var lastDispatch: Long? = null

    internal suspend fun paceRequest() {
        if (message() != null) return
        lastDispatch?.let { kotlinx.coroutines.delay(1_000 - (elapsedMs() - it)) }
        lastDispatch = elapsedMs()
    }

    companion object {
        private var shared: DcardCooldown? = null

        @Synchronized
        fun from(context: Context): DcardCooldown {
            shared?.let { return it }
            val prefs = context.getSharedPreferences("dcard_requests", Context.MODE_PRIVATE)
            val cooldown = DcardCooldown(prefs.getLong("retry_at", 0), { prefs.edit().putLong("retry_at", it).apply() })
            shared = cooldown
            return cooldown
        }

        fun checkErrorDocument(view: WebView, onResult: (Boolean) -> Unit) {
            val script = """
                (() => {
                  const page = document.getElementById('cf-error-details');
                  const code = page?.querySelector('.cf-error-code')?.textContent.trim();
                  const heading = page?.querySelector('h1')?.textContent.trim();
                  const body = document.body;
                  const plain = body?.childElementCount === 0 || (body?.childElementCount === 1 && body.firstElementChild.tagName === 'PRE');
                  return code === '1015' || /^Error(?: code)?\s*:?\s*1015\b/i.test(heading || '') ||
                    (plain && /^error code:\s*1015$/i.test(body.textContent.trim()));
                })()
            """.trimIndent()
            view.evaluateJavascript(script) { onResult(it == "true") }
        }

        fun appliesTo(url: String?): Boolean {
            val host = url?.toHttpUrlOrNull()?.host ?: return false
            return host == "dcard.tw" || host.endsWith(".dcard.tw")
        }
    }
}
