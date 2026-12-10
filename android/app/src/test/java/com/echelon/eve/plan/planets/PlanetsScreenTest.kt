package com.echelon.eve.plan.planets

import com.echelon.eve.plan.planets.PlanetsFixtures.NOW
import com.echelon.eve.plan.planets.PlanetsFixtures.barren
import com.echelon.eve.plan.planets.PlanetsFixtures.gas
import com.echelon.eve.plan.planets.PlanetsFixtures.lava
import com.echelon.eve.plan.planets.PlanetsFixtures.names
import com.echelon.eve.plan.planets.PlanetsFixtures.storm
import com.echelon.eve.ui.components.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanetsScreenTest {
    private val all = listOf(lava, barren, storm, gas)

    @Test fun searchMatchesPlanetSystemAndProduct() {
        assertEquals(listOf(lava), filterColonies(all, "lava", false, names, NOW))
        assertEquals(listOf(lava), filterColonies(all, " tama ", false, names, NOW))
        assertEquals(listOf(barren), filterColonies(all, "MICRO", false, names, NOW))
        assertEquals(listOf(storm, gas), filterColonies(all, "perimeter", false, names, NOW))
        assertEquals(all, filterColonies(all, "", false, names, NOW))
        assertEquals(emptyList<Colony>(), filterColonies(all, "plasma", false, names, NOW))
    }

    @Test fun attentionKeepsExpiredAndExpiring() {
        assertEquals(listOf(lava, storm), filterColonies(all, "", true, names, NOW))
        assertEquals(listOf(storm), filterColonies(all, "ionic", true, names, NOW))
    }

    @Test fun rowsThatNeedAttentionOrAreLinkedStartOpen() {
        assertTrue(startsOpen(lava, null, NOW))
        assertTrue(startsOpen(storm, null, NOW))
        assertFalse(startsOpen(barren, null, NOW))
        assertTrue(startsOpen(barren, barren.id, NOW))
        assertFalse(startsOpen(gas, barren.id, NOW))
    }

    @Test fun extractorWordsFollowTheWeb() {
        assertEquals("Expired 5h ago" to Tone.Danger, extractorWord(lava.ext[0], NOW))
        assertEquals("Expires in 7h" to Tone.Warn, extractorWord(lava.ext[1], NOW))
        assertEquals("Expires in 2d 4h" to Tone.Neutral, extractorWord(barren.ext[0], NOW))
        assertEquals("No expiry known" to Tone.Neutral, extractorWord(Extractor(2267), NOW))
        assertEquals("just now", planetsAgo(NOW - 60_000, NOW))
        assertEquals("3 min ago", planetsAgo(NOW - 180_000, NOW))
    }

    @Test fun theClockMovesExtractorsOnWithoutASync() {
        // Seven hours later the lava colony's second extractor has stopped too, and the storm colony's is within a day.
        val later = NOW + 8 * 3_600_000L
        assertEquals(ExtractorState.Expired, lava.ext[1].stateAt(later))
        assertEquals("Expired 1h ago" to Tone.Danger, extractorWord(lava.ext[1], later))
        // Two days on, the barren colony's Microorganisms (40 h) ran out and its Base Metals (52 h) ends within a day.
        val twoDays = NOW + 48 * 3_600_000L
        assertEquals(ExtractorState.Expired, barren.worstAt(twoDays))
        assertTrue(barren.needsAttention(twoDays))
        assertEquals(PlanetsSummary(colonies = 4, expired = 3, soon = 0), PlanetsFixtures.data.summaryAt(twoDays))
        assertEquals(PlanetsSummary(colonies = 4, expired = 1, soon = 1), PlanetsFixtures.data.summaryAt(NOW))
        assertEquals(null, gas.worstAt(NOW))
    }

    @Test fun colonyFactsCountPinsFactoriesAndLinks() {
        assertEquals("14 pins · 3 factories · 12 links", colonyFacts(barren))
        assertEquals("7 pins · 1 factory · 5 links", colonyFacts(storm))
        assertEquals("Details still loading", colonyFacts(gas))
    }

    @Test fun systemNamesFallBackToResolvedNames() {
        val n = PlanetsNames(types = mapOf(30000144L to "Perimeter"))
        assertEquals("Perimeter", n.system(30000144))
        assertEquals(null, n.sec(30000144))
        assertEquals("Unknown system", n.system(null))
    }
}
