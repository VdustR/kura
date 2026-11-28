package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.SiteId

/**
 * Central ordered registry for all active [SiteSource] plugins.
 * Automatically wraps sources with [CachingSiteSource] unless already wrapped,
 * preserving registration order across iteration and lookup.
 */
class SourceRegistry private constructor(val byId: Map<SiteId, SiteSource>) {
    val all: List<SiteSource> = byId.values.toList()

    val orderedSiteIds: Set<SiteId>
        get() = byId.keys

    operator fun get(siteId: SiteId): SiteSource? = byId[siteId]

    class Builder(private val diskStore: PostDetailDiskStore? = null) {
        private val sources = linkedMapOf<SiteId, SiteSource>()

        fun register(source: SiteSource, enableCache: Boolean = true): Builder = apply {
            require(source.siteId !in sources) { "Duplicate site registration: ${source.siteId}" }
            val wrapped = if (enableCache && source !is CachingSiteSource) {
                CachingSiteSource(delegate = source, diskStore = diskStore)
            } else {
                source
            }
            sources[source.siteId] = wrapped
        }

        fun build(): SourceRegistry = SourceRegistry(sources.toMap())
    }

    companion object {
        fun build(diskStore: PostDetailDiskStore? = null, block: Builder.() -> Unit): SourceRegistry =
            Builder(diskStore).apply(block).build()
    }
}
