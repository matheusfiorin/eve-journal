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
        assertEquals(listOf(lava), filterColonies(all, "lava", false, names))
        assertEquals(listOf(lava), filterColonies(all, " tama ", false, names))
        assertEquals(listOf(barren), filterColonies(all, "MICRO", false, names))
        assertEquals(listOf(storm, gas), filterColonies(all, "perimeter", false, names))
        assertEquals(all, filterColonies(all, "", false, names))
        assertEquals(emptyList<Colony>(), filterColonies(all, "plasma", false, names))
    }

    @Test fun attentionKeepsExpiredAndExpiring() {
        assertEquals(listOf(lava, storm), filterColonies(all, "", true, names))
        assertEquals(listOf(storm), filterColonies(all, "ionic", true, names))
    }

    @Test fun rowsThatNeedAttentionOrAreLinkedStartOpen() {
        assertTrue(startsOpen(lava, null))
        assertTrue(startsOpen(storm, null))
        assertFalse(startsOpen(barren, null))
        assertTrue(startsOpen(barren, barren.id))
        assertFalse(startsOpen(gas, barren.id))
    }

    @Test fun extractorWordsFollowTheWeb() {
        assertEquals("Expired 5h ago" to Tone.Danger, extractorWord(lava.ext[0], NOW))
        assertEquals("Expires in 7h" to Tone.Warn, extractorWord(lava.ext[1], NOW))
        assertEquals("Expires in 2d 4h" to Tone.Neutral, extractorWord(barren.ext[0], NOW))
        assertEquals("No expiry known" to Tone.Neutral, extractorWord(Extractor(2267), NOW))
        assertEquals("just now", planetsAgo(NOW - 60_000, NOW))
        assertEquals("3 min ago", planetsAgo(NOW - 180_000, NOW))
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
