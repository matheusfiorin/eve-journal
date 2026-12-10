package com.echelon.eve.nav.search

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.Feature
import com.echelon.eve.nav.FeatureRegistry
import com.echelon.eve.nav.SubScreen
import com.echelon.eve.ui.EchelonIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The registry as the search's screen source: tabs in bar order, hub order within a tab, hidden screens left out. */
class SearchScreensTest {
    private fun screen(key: String, title: String, order: Int = 100, visible: (Pilot?) -> Boolean = { true }, home: Boolean = false) =
        SubScreen(key, title, "", EchelonIcons.Plan, order = order, visible = visible, home = home) {}

    // Registered out of order, and across tabs, to show that the bar and the hub decide the order.
    private val registry = FeatureRegistry(listOf(object : Feature {
        override val destination = Destination.Plan
        override fun install(registry: FeatureRegistry) {
            registry.register(Destination.Corp, screen("starbases", "Starbases"))
            registry.register(Destination.Fly, screen("timers", "Timers", order = 20))
            registry.register(Destination.Plan, screen("trade", "Trade", order = 30))
            registry.register(Destination.Fly, screen("cockpit", "Cockpit", order = 10))
            registry.register(Destination.Plan, screen("mining", "Mine", order = 10))
            registry.register(Destination.Pilot, screen("mail", "EVE Mail", visible = { it == Pilot.Decxus }))
            registry.register(Destination.Corp, screen("overview", "Overview", order = 50, home = true))
        }
    }))

    @Test fun everyTabInBarOrderAndEachTabInHubOrder() {
        // The bar is Fly, Plan, Pilot, Corp (Destination.entries), whatever order the screens were registered in.
        assertEquals(listOf(
            ScreenEntry("Fly", "Fly", "cockpit", "Cockpit"),
            ScreenEntry("Fly", "Fly", "timers", "Timers"),
            ScreenEntry("Plan", "Plan", "mining", "Mine"),
            ScreenEntry("Plan", "Plan", "trade", "Trade"),
            ScreenEntry("Pilot", "Pilot", "mail", "EVE Mail"),
            ScreenEntry("Corp", "Corp", "overview", "Overview"),
            ScreenEntry("Corp", "Corp", "starbases", "Starbases"),
        ), registry.searchScreens(Pilot.Decxus))
    }

    @Test fun aScreenHiddenForThePilotIsNotSearchable() {
        for (pilot in listOf(null, Pilot.Fiofka)) {
            val keys = registry.searchScreens(pilot).map { it.key }
            assertTrue("$pilot: $keys", "mail" !in keys)
            assertEquals(6, keys.size)
        }
    }

    @Test fun theAppsOwnScreensAreAllFoundUnderTheirTab() {
        val app = FeatureRegistry() // the app's own features
        val entries = app.searchScreens(null)
        assertEquals(Destination.entries.flatMap { d -> (listOfNotNull(app.home(d)?.takeIf { it.visible(null) }) + app.entries(d)).map { "${d.name}/${it.key}" } }, entries.map { "${it.destination}/${it.key}" })
        assertTrue(entries.all { e -> Destination.valueOf(e.destination).label == e.tab })
        // And through the index, each one opens the screen it names.
        val items = SearchSources.screens(entries)
        assertEquals(entries.size + 1, items.size)
        assertEquals("screens that share a title or a key still have their own ids", items.size, items.distinctBy { it.id }.size)
        assertTrue(entries.zip(items).all { (e, i) -> i.target == SearchTarget.Screen(e.destination, e.key) && i.label == e.title })
    }
}
