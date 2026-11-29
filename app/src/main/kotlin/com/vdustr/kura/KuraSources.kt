package com.vdustr.kura

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.BrowserPageFetcher
import com.vdustr.kura.source.api.PostDetailDiskStore
import com.vdustr.kura.source.api.RetryAfterCooldown
import com.vdustr.kura.source.api.SourceRegistry
import com.vdustr.kura.source.buondua.BuonduaSource
import com.vdustr.kura.source.cosplaytele.CosplayTeleSource
import com.vdustr.kura.source.dcard.DcardSexSource
import com.vdustr.kura.source.dcard.WebViewJsonFetcher
import com.vdustr.kura.source.elitebabes.EliteBabesSource
import com.vdustr.kura.source.everia.EveriaSource
import com.vdustr.kura.source.fourkhd.FourKhdSource
import com.vdustr.kura.source.jkf.JkfSource
import com.vdustr.kura.source.misskon.MissKonSource
import com.vdustr.kura.source.pornpics.PornPicsSource
import com.vdustr.kura.source.ptt.PttBeautySource
import com.vdustr.kura.source.v2ph.V2phSource
import okhttp3.OkHttpClient

internal fun createSourceRegistry(
    okHttpClient: OkHttpClient,
    mediaResolver: MediaResolver,
    webViewBrowserFetcher: BrowserPageFetcher,
    jsonFetcher: WebViewJsonFetcher,
    diskStore: PostDetailDiskStore,
    minPushCount: () -> Int,
): SourceRegistry = SourceRegistry.build(diskStore = diskStore) {
    register(
        PttBeautySource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
            minPushCountProvider = minPushCount,
        ),
    )
    val jkfBoardCooldown = RetryAfterCooldown("JKF")
    register(
        JkfSource(
            boardCooldown = jkfBoardCooldown,
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
            siteId = SiteId.JKF_CLASSIC_BEAUTY,
            boardId = "1140",
            boardTitle = "JKF 經典美圖",
            browserPageFetcher = webViewBrowserFetcher,
        ),
    )
    register(
        JkfSource(
            boardCooldown = jkfBoardCooldown,
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
            siteId = SiteId.JKF_COOL_PHOTO,
            boardId = "234",
            boardTitle = "JKF 清涼寫真",
            browserPageFetcher = webViewBrowserFetcher,
        ),
    )
    register(
        DcardSexSource(
            fetcher = jsonFetcher,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        EveriaSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        BuonduaSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        V2phSource(
            browserPageFetcher = webViewBrowserFetcher,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        CosplayTeleSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        FourKhdSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        MissKonSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        EliteBabesSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    register(
        PornPicsSource(
            okHttpClient = okHttpClient,
            mediaResolver = mediaResolver,
        ),
    )
    SiteId.entries.filter { it.v2phDirectory != null }.forEach { site ->
        register(V2phSource(webViewBrowserFetcher, mediaResolver, siteId = site))
    }
}
