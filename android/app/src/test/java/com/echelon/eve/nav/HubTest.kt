package com.echelon.eve.nav

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.components.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hub's layout (sections, cards) and its rows' live values. */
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
        // The Cockpit leads the Fly hub.
        assertEquals("cockpit", registry.entries(Destination.Fly).first().key)
    }

    @Test fun thePilotHubReadsCharacterMoneyCommunicationThenReference() {
        val registry = FeatureRegistry()
        assertEquals(listOf(
            "In flight: cockpit, timers, wing, live, fit",
        ), shape(hubBlocks(registry.entries(Destination.Fly))))
        assertEquals(listOf(
            "Character: profile, clones, skills, skillbrowser",
            "Money and industry: wallet, orders, contracts, jobs",
            "Communication: mail, calendar, contacts",
            "Combat and reference: killmails, items, server",
        ), shape(hubBlocks(registry.entries(Destination.Pilot))))
    }

    @Test fun theBottomBarReadsPlanFlyPilotCorp() =
        assertEquals(listOf("Plan", "Fly", "Pilot", "Corp"), Destination.entries.map { it.label })

    @Test fun aCountdownReadsLikeTheCountdown() {
        val now = 1_000_000L
        assertEquals(RowLive("Tama", "4:05", Tone.Neutral, "4 min left"), RowLive.countdown(now + 245_000, now, "Tama"))
        assertEquals(Tone.Warn, RowLive.countdown(now + 30_000, now).tone)
        assertEquals(RowLive(null, "Done", Tone.Ok, "Done"), RowLive.countdown(now - 1, now))
    }
}
