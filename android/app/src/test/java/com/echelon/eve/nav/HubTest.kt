package com.echelon.eve.nav

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.components.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hub's layout (sections, cards), the tabs' homes and its rows' live values. */
class HubTest {
    private val icon = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 20f, viewportHeight = 20f).build()
    private fun screen(key: String, order: Int, section: String?) = SubScreen(key, key, "", icon, order, section = section) {}
    private fun card(key: String, order: Int) = SubScreen(key, key, "", icon, order, card = { _, _ -> }) {}

    private fun shape(blocks: List<HubBlock>) = blocks.map { b ->
        when (b) {
            is HubBlock.Card -> "card ${b.screen.key}"
            is HubBlock.Section -> "${b.title}: ${b.screens.joinToString { it.key }}"
        }
    }

    @Test fun rowsGroupUnderTheirSectionInTheOrderOfTheirFirstRow() {
        val entries = listOf(screen("a", 1, "In flight"), screen("b", 2, "Character"), screen("c", 3, "In flight"), screen("d", 4, null))
        assertEquals(listOf("In flight: a, c", "Character: b", "null: d"), shape(hubBlocks(entries)))
    }

    @Test fun aCardStandsAloneWhereItFalls() {
        val entries = listOf(card("overview", 0), screen("starbases", 10, "Towers"), screen("wallet", 30, "Corporation"))
        assertEquals(listOf("card overview", "Towers: starbases", "Corporation: wallet"), shape(hubBlocks(entries)))
        assertEquals(3, hubBlocks(entries).map { it.key }.toSet().size)
    }

    @Test fun noEntriesNoBlocks() = assertEquals(emptyList<HubBlock>(), hubBlocks(emptyList()))

    @Test fun everyRegisteredRowHasASection() {
        val registry = FeatureRegistry()
        for (d in Destination.entries) {
            val rows = registry.entries(d).filter { it.card == null }
            assertTrue("${d.name} has no rows", rows.isNotEmpty())
            assertTrue("${d.name}: ${rows.filter { it.section == null }.map { it.key }} have no section", rows.all { it.section != null })
        }
    }

    @Test fun flyAndCorpOpenOnTheirHomePlanAndPilotOnTheirHub() {
        val registry = FeatureRegistry()
        assertEquals("cockpit", registry.home(Destination.Fly)?.key)
        assertEquals("overview", registry.home(Destination.Corp)?.key)
        assertNull(registry.home(Destination.Plan))
        assertNull(registry.home(Destination.Pilot))
        // A home is the tab's root, never one of its rows; the rest is what the home offers (Fly: its shortcuts, in order).
        for (d in Destination.entries) assertTrue(d.name, registry.entries(d).none { it.home })
        assertEquals(listOf("timers", "wing", "fit"), registry.entries(Destination.Fly).map { it.key })
        assertEquals(listOf("starbases", "structures", "refuel", "wallet", "members", "industry", "customs", "assets"), registry.entries(Destination.Corp).map { it.key })
        // Where I am left the list: its route opens the Cockpit (RouteAliasTest).
        assertNull(registry.find(Destination.Fly, "live"))
    }

    @Test fun aDestinationHasAtMostOneHome() {
        fun home(key: String) = SubScreen(key, key, "", icon, home = true) {}
        fun build(vararg screens: Pair<Destination, SubScreen>) = FeatureRegistry(listOf(object : Feature {
            override val destination = Destination.Fly
            override fun install(registry: FeatureRegistry) { screens.forEach { (d, s) -> registry.register(d, s) } }
        }))
        assertThrows(IllegalArgumentException::class.java) { build(Destination.Fly to home("cockpit"), Destination.Fly to home("console")) }
        // A body for the root only makes sense on the home.
        assertThrows(IllegalArgumentException::class.java) { build(Destination.Fly to SubScreen("timers", "Timers", "", icon, homeBody = { _, _ -> }) {}) }
        // One home in each of two destinations is fine, and the home is not listed with the rows.
        val r = build(Destination.Fly to home("cockpit"), Destination.Corp to home("overview"), Destination.Fly to screen("timers", 5, "In flight"))
        assertEquals("cockpit", r.home(Destination.Fly)?.key)
        assertEquals("overview", r.home(Destination.Corp)?.key)
        assertEquals(listOf("timers"), r.entries(Destination.Fly).map { it.key })
        assertEquals("a home still answers its key", "cockpit", r.find(Destination.Fly, "cockpit")?.key)
    }

    /** The pilot's own card (portrait, name, title; it opens the profile) on top, then the sections. */
    @Test fun thePilotHubReadsThePilotThenCharacterMoneyCommunicationThenReference() {
        val registry = FeatureRegistry()
        assertEquals(listOf(
            "card profile",
            "Character: clones, skills, skillbrowser",
            "Money and industry: wallet, orders, contracts, jobs",
            "Communication: mail, calendar, contacts",
            "Combat and reference: logbook, killmails, items, server",
        ), shape(hubBlocks(registry.entries(Destination.Pilot))))
    }

    @Test fun thePlanHubReadsNextUpActivitiesMarketNavigationThenWing() {
        val registry = FeatureRegistry()
        assertEquals(listOf(
            "card nextup",
            "Activities: explore, mining, planets, industry, fitting",
            "Market: market, trade, sell, haul",
            "Navigation: map",
            "Wing: crew, goals",
        ), shape(hubBlocks(registry.entries(Destination.Plan))))
        assertEquals("Star map", registry.find(Destination.Plan, "map")?.title)
        assertEquals("Planets", registry.find(Destination.Plan, "planets")?.title)
    }

    @Test fun theBottomBarReadsFlyPlanPilotCorp() =
        assertEquals(listOf("Fly", "Plan", "Pilot", "Corp"), Destination.entries.map { it.label })

    @Test fun aCountdownReadsLikeTheCountdown() {
        val now = 1_000_000L
        assertEquals(RowLive("Tama", "4:05", Tone.Neutral, "4 min left"), RowLive.countdown(now + 245_000, now, "Tama"))
        assertEquals(Tone.Warn, RowLive.countdown(now + 30_000, now).tone)
        assertEquals(RowLive(null, "Done", Tone.Ok, "Done"), RowLive.countdown(now - 1, now))
    }
}
