package com.vdustr.kura.core.prefetch

import com.vdustr.kura.core.model.SiteId
import java.io.File

/**
 * Resolves L3 Offline Vault files so Reader and SmartPrefetcher can load local archived media
 * without hitting L2 Disk Cache or the network.
 */
interface VaultMediaLocator {
    fun findLocalMediaFile(siteId: SiteId, postId: String, mediaId: String): File?
}

object NoOpVaultMediaLocator : VaultMediaLocator {
    override fun findLocalMediaFile(siteId: SiteId, postId: String, mediaId: String): File? = null
}
