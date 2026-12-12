package com.echelon.eve.nav.search

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SolarSystem
import com.echelon.eve.plan.market.MarketCatalog
import com.echelon.eve.ui.format.secLabel

// What the global search can find, in the website's source order (ui/shell.js sources()): screens, then actions, then
// solar systems, then (the app's own) market items. Each source is a function of plain data, so the index is tested without the registry, the container
// or the network (secLabel lives beside Compose colours, but runs in JVM tests); FeatureRegistry.searchScreens (SearchScreens.kt) is the one place that reads the registry.

/** One registered screen as the search sees it: plain data, so the index can be tested without the registry. */
data class ScreenEntry(val destination: String, val tab: String, val key: String, val title: String)

object SearchSources {
    /** Between a system's region and its security in the hint. */
    private const val DOT = " · "

    /**
     * Every screen in the order given, hint = its tab label (empty when the title is the tab's own name, as on the
     * website), then Settings (SearchTarget.Settings, label "Settings", hint ""). Settings is a screen here and never
     * an action too, so it is listed once.
     */
    fun screens(entries: List<ScreenEntry>): List<SearchItem> =
        entries.map {
            SearchItem(SearchKind.Screen, SearchTarget.Screen(it.destination, it.key), it.title, it.tab.takeIf { t -> t != it.title }.orEmpty())
        } +
            SearchItem(SearchKind.Screen, SearchTarget.Settings, "Settings")

    /**
     * Refresh EVE data (Action("refresh")), then "Fly as <name>" (Action("fly-as:<id>")) for each connected pilot who
     * is not flying, in Pilot order. Only actions that do exactly what they say, at once: nothing here deletes, sends
     * or spends, so the search never needs to ask before running one.
     */
    fun shellActions(flying: Pilot?, connected: List<Pilot>): List<SearchItem> {
        val refresh = SearchItem(SearchKind.Action, SearchTarget.Action("refresh"), "Refresh EVE data", "Sync from EVE now")
        // The website's "Switch pilot", one row per pilot, so a pick switches straight to that pilot.
        val flyAs = Pilot.entries.filter { it in connected && it != flying }.map {
            SearchItem(SearchKind.Action, SearchTarget.Action("fly-as:${it.id}"), "Fly as ${it.displayName}", "Switch the flying pilot")
        }
        return listOf(refresh) + flyAs
    }

    /**
     * Every system, hint "<Region> · <secLabel>" (just the sec when the region is unknown), sec = true-sec, in
     * ascending id order. That is the website's order (Object.entries walks numeric keys ascending), and it matters:
     * equal scores keep it and results stop at 40, so another order would show other systems for a short query.
     */
    fun systems(systems: Collection<SolarSystem>, regionName: (Long) -> String?): List<SearchItem> =
        systems.sortedBy(SolarSystem::id).map { s ->
            val sec = secLabel(s.sec)
            val hint = regionName(s.region)?.takeIf { it.isNotBlank() }?.let { it + DOT + sec } ?: sec
            SearchItem(SearchKind.System, SearchTarget.System(s.id), s.name, hint, s.sec)
        }

    /**
     * Every item in the market catalog, hint "Market · <group above> › <group>", in the catalog's order. They come after
     * the systems, so a system and an item with the same score list the system first, and an empty query lists neither.
     */
    fun items(catalog: MarketCatalog): List<SearchItem> {
        val hints = HashMap<Int, String>()
        return catalog.items.map { item ->
            val hint = hints.getOrPut(item.group) {
                catalog.path(item.group).takeLast(2).joinToString(" › ") { it.name }.let { if (it.isEmpty()) "Market" else "Market$DOT$it" }
            }
            SearchItem(SearchKind.Item, SearchTarget.Item(item.id), item.name, hint)
        }
    }
}

/** The searchable items in the website's source order: screens, actions, systems, then market items. */
class SearchIndex(val screens: List<SearchItem>, val actions: List<SearchItem>, val systems: List<SearchItem>, val items: List<SearchItem> = emptyList()) {
    /** Built once: equal scores keep this order (Search.rank's sort is stable). */
    val all: List<SearchItem> = screens + actions + systems + items

    fun rank(query: String, recents: List<String> = emptyList()): SearchResults = Search.rank(query, all, recents)

    companion object {
        val Empty = SearchIndex(emptyList(), emptyList(), emptyList())
    }
}
