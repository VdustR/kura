package com.vdustr.kura.core.download

import com.vdustr.kura.source.api.BrowseFirstQueue
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

internal fun siteKey(url: String) = url.toHttpUrlOrNull()?.host.orEmpty().removePrefix("www.")

class SiteTransferQueue {
    private val lanes = ConcurrentHashMap<String, BrowseFirstQueue>()

    suspend fun <T> run(sourceUrl: String, transfer: suspend () -> T): T =
        lanes.getOrPut(siteKey(sourceUrl)) { BrowseFirstQueue() }.withPermit { transfer() }
}
