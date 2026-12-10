package com.echelon.eve.nav.search

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.FeatureRegistry

// The registry as the search's screen source. Kept apart from SearchSources.kt so everything else in the index stays
// plain Kotlin; this is the only part that needs the registry (and so Compose).

/**
 * The screens the flying [pilot] can open, every tab in bar order (Destination.entries), each tab's entries in hub
 * order. A screen hidden by its `visible` stays out, as on the hub. Read at run time, so a screen that moves to another
 * tab is found there with no change here.
 */
fun FeatureRegistry.searchScreens(pilot: Pilot?): List<ScreenEntry> = Destination.entries.flatMap { tab ->
    entries(tab, pilot).map { ScreenEntry(tab.name, tab.label, it.key, it.title) }
}
