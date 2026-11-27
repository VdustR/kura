package com.vdustr.kura.source.api

import com.vdustr.kura.core.model.SiteId

/**
 * Central ordered registry for all active [SiteSource] plugins.
 * Automatically wraps sources with [CachingSiteSource] unless already wrapped,
 * keeping registration in `KuraApplication` declarative and one-line per site.
 */
class SourceRegistry private constructor(val all: List<SiteSource>) {
    val byId: Map<SiteId, SiteSource> = all.associateByTo(LinkedHashMap()) { it.siteId }

    val orderedSiteIds: Set<SiteId>
        get() = byId.keys

    operator fun get(siteId: SiteId): SiteSource? = byId[siteId]

    class Builder {
        private val sources = mutableListOf<SiteSource>()

        fun register(source: SiteSource, enableCache: Boolean = true): Builder = apply {
            val wrapped = if (enableCache && source !is CachingSiteSource) {
                CachingSiteSource(delegate = source)
            } else {
                source
            }
            sources.add(wrapped)
        }

        fun build(): SourceRegistry = SourceRegistry(sources.toList())
    }

    companion object {
        fun build(block: Builder.() -> Unit): SourceRegistry = Builder().apply(block).build()
    }
}
