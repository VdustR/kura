package com.vdustr.kura.core.network

import android.content.Context
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class DcardCooldown(
    initialDeadline: Long = 0,
    private val saveDeadline: (Long) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    internal val requestMutex = kotlinx.coroutines.sync.Mutex()
    private var deadline = initialDeadline

    @Synchronized
    fun message(): String? = (deadline - now()).takeIf { it > 0 }?.let(::notice)

    @Synchronized
    fun record(retryAfter: String?): String {
        val received = now()
        deadline = maxOf(deadline, retryDeadline(retryAfter, received))
        saveDeadline(deadline)
        return notice(deadline - received)
    }

    private fun notice(remaining: Long): String {
        val seconds = remaining / 1000 + if (remaining % 1000 > 0) 1 else 0
        return "Dcard 請求過於頻繁，請在 $seconds 秒後重試。"
    }

    companion object {
        fun from(context: Context): DcardCooldown {
            val prefs = context.getSharedPreferences("dcard_requests", Context.MODE_PRIVATE)
            return DcardCooldown(prefs.getLong("retry_at", 0), { prefs.edit().putLong("retry_at", it).apply() })
        }

        fun appliesTo(url: String?): Boolean {
            val host = url?.toHttpUrlOrNull()?.host ?: return false
            return host == "dcard.tw" || host.endsWith(".dcard.tw")
        }
    }
}

internal fun retryDeadline(header: String?, now: Long): Long {
    val value = header?.trim().orEmpty()
    if (value.isNotEmpty() && value.all { it in '0'..'9' }) {
        val seconds = value.toLongOrNull() ?: return Long.MAX_VALUE
        return if (seconds > (Long.MAX_VALUE - now) / 1000) Long.MAX_VALUE else now + seconds * 1000
    }
    val date = runCatching { Headers.headersOf("Retry-After", value).getDate("Retry-After") }.getOrNull()
    return date?.time?.coerceAtLeast(now) ?: (now + 60_000)
}
