package com.vdustr.kura.core.download

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

internal fun siteKey(url: String) = url.toHttpUrlOrNull()?.host.orEmpty().removePrefix("www.")

class SiteTransferQueue {
    private val lanes = ConcurrentHashMap<String, Mutex>()

    suspend fun <T> run(sourceUrl: String, transfer: suspend () -> T): T =
        lanes.getOrPut(siteKey(sourceUrl)) { Mutex() }.withLock { transfer() }
}
