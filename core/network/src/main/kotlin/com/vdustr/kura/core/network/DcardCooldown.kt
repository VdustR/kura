package com.vdustr.kura.core.network

import android.content.Context
import com.vdustr.kura.source.api.RetryAfterCooldown
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class DcardCooldown(
    initialDeadline: Long = 0,
    saveDeadline: (Long) -> Unit = {},
    now: () -> Long = System::currentTimeMillis,
) : RetryAfterCooldown("Dcard", initialDeadline, saveDeadline, now) {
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
