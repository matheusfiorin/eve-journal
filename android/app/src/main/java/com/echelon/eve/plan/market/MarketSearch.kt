package com.echelon.eve.plan.market

import com.echelon.eve.nav.search.MarketEntry

/** The catalog as the global search indexes it (SearchSources.items): each item with its market groups from the top down. */
fun MarketCatalog.searchEntries(): List<MarketEntry> {
    // Many items share a group, so each group's path is built once.
    val paths = HashMap<Int, List<String>>()
    return items.map { item -> MarketEntry(item.id, item.name, paths.getOrPut(item.group) { path(item.group).map { it.name } }) }
}
