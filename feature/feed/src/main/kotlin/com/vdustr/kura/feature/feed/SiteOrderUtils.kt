package com.vdustr.kura.feature.feed

import com.vdustr.kura.core.model.SiteId

fun resolveOrderedSites(savedNames: List<String>, defaultOrder: List<SiteId> = SiteId.entries): List<SiteId> {
    val defaultSet = defaultOrder.toSet()
    val resolved = LinkedHashSet<SiteId>()
    for (name in savedNames) {
        val site = runCatching { SiteId.valueOf(name.trim()) }.getOrNull() ?: continue
        if (site in defaultSet) {
            resolved.add(site)
        }
    }
    for (site in defaultOrder) {
        resolved.add(site)
    }
    return resolved.toList()
}

fun moveSite(order: List<SiteId>, fromIndex: Int, toIndex: Int): List<SiteId> {
    if (fromIndex !in order.indices || toIndex !in order.indices || fromIndex == toIndex) {
        return order
    }
    val mutable = order.toMutableList()
    val item = mutable.removeAt(fromIndex)
    mutable.add(toIndex, item)
    return mutable.toList()
}
