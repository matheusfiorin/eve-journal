package com.echelon.eve.plan.nextup

import com.echelon.eve.core.nextup.NextUpMarket
import com.echelon.eve.core.nextup.NextUpOpen
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.core.nextup.NextUpStep
import com.echelon.eve.core.nextup.nextUpSentences
import com.echelon.eve.core.nextup.nextUpSpokenFigure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows as the website's nextup.js words them (tests/android-nextup.test.js pins the bridge to it). */
object NextUpFixtures {
    val training = NextUpStep(kind = "alert", label = "Training", title = "Queue more skills", why = "Your queue runs out in 5h.",
        button = "Open training", open = NextUpOpen("Pilot", "skills"))
    val jobs = NextUpStep(kind = "alert", label = "Jobs", title = "Deliver 1 finished job", why = "Fiofka can collect the output and start the next run.",
        figure = "1", note = "ready", button = "Open jobs", open = NextUpOpen("Pilot", "jobs"))
    val industry = NextUpStep(kind = "passive", act = "industry", label = "Industry", title = "Start Hobgoblin I",
        why = "4.1M ISK to start, pays back in 1.3 days, and it builds while you fly.", figure = "+12.4M", note = "ISK/day",
        button = "Plan the build", open = NextUpOpen("Plan", "industry"))
    val mining = NextUpStep(kind = "active", act = "mining", label = "Mining", title = "Mine Veldspar at Tama",
        why = "3 jumps in your Venture · quiet last hour.", figure = "8.1M", note = "ISK/hour", button = "Show the belts", open = NextUpOpen("Plan", "mining"))
    val goal = NextUpStep(kind = "together", label = "Goal", title = "Buy the hull", why = "Next step toward “Get a Retriever”, due 2026-12-20.",
        figure = "1/2", note = "steps done", button = "Open goals", open = NextUpOpen("Plan", "goals"))
    val all = listOf(training, jobs, industry, mining, goal)

    val complete = NextUpState(steps = all, pricing = true, market = NextUpMarket.Ready, connected = true, pilot = "Fiofka", loaded = true)
    val loading = NextUpState()
    val marketLoading = NextUpState(steps = listOf(training, jobs), pricing = false, market = NextUpMarket.Loading, connected = true, pilot = "Fiofka", loaded = true)
    val marketFailed = marketLoading.copy(market = NextUpMarket.Failed)
    val empty = NextUpState(market = NextUpMarket.Ready, connected = true, pilot = "Fiofka", loaded = true)
    val notConnected = NextUpState(steps = listOf(jobs, goal), market = NextUpMarket.Ready, connected = false, pilot = "Decxus", loaded = true)
}

class NextUpSectionTest {
    private val f = NextUpFixtures

    @Test fun aRowReadsAsOneLine() {
        assertEquals("Jobs. Deliver 1 finished job. Fiofka can collect the output and start the next run. 1 ready. Open jobs", nextUpSpoken(f.jobs))
        assertEquals("Training. Queue more skills. Your queue runs out in 5h. Open training", nextUpSpoken(f.training))
    }

    @Test fun figuresReadAloud() {
        assertEquals("Industry. Start Hobgoblin I. 4.1M ISK to start, pays back in 1.3 days, and it builds while you fly. +12.4M ISK per day. Plan the build", nextUpSpoken(f.industry))
        assertEquals("Goal. Buy the hull. Next step toward “Get a Retriever”, due 2026-12-20. 1 of 2 steps done. Open goals", nextUpSpoken(f.goal))
        assertEquals("8.1M ISK per hour", nextUpSpokenFigure("8.1M", "ISK/hour"))
        assertEquals("5h left", nextUpSpokenFigure("5h", "left"))
        assertEquals("ready", nextUpSpokenFigure(null, "ready"))
        assertNull(nextUpSpokenFigure(" ", null))
    }

    @Test fun sentencesNeverDoubleTheirStops() {
        assertEquals("A. B. C", nextUpSentences("A.", " B ", null, "", "C"))
        assertEquals("Ready? Next", nextUpSentences("Ready?", "Next"))
        assertEquals("ISK per hour", nextUpSpokenFigure(null, "ISK / hour"))
    }

    @Test fun notLoadedShowsTheSkeletonAlone() {
        assertEquals(NextUpParts(loading = true), nextUpSectionParts(f.loading))
        // Rows left over from before don't matter until the first answer.
        assertEquals(NextUpParts(loading = true), nextUpSectionParts(f.complete.copy(loaded = false)))
    }

    @Test fun completeShowsTheRowsAndNothingElse() {
        assertEquals(NextUpParts(rows = f.all), nextUpSectionParts(f.complete))
    }

    @Test fun atMostFiveRows() {
        val six = f.complete.copy(steps = f.all + f.training.copy(title = "Sixth"))
        assertEquals(f.all, nextUpSectionParts(six).rows)
    }

    @Test fun marketLoadingKeepsTheRowsAndPricesBelow() {
        val p = nextUpSectionParts(f.marketLoading)
        assertEquals(listOf(f.training, f.jobs), p.rows)
        assertTrue(p.pricing)
        assertFalse(p.empty || p.marketFailed || p.loading)
        assertNull(p.connect)
        // With no row ready yet it is still pricing, not "nothing to suggest".
        assertEquals(NextUpParts(pricing = true), nextUpSectionParts(f.marketLoading.copy(steps = emptyList())))
        // The picks are in: no skeleton, whatever the market flag says.
        assertFalse(nextUpSectionParts(f.marketLoading.copy(pricing = true)).pricing)
    }

    @Test fun marketFailedHintsAndNeverPrices() {
        val p = nextUpSectionParts(f.marketFailed)
        assertEquals(listOf(f.training, f.jobs), p.rows)
        assertTrue(p.marketFailed)
        assertFalse(p.pricing || p.empty)
        assertEquals(NextUpParts(marketFailed = true), nextUpSectionParts(f.marketFailed.copy(steps = emptyList())))
        assertFalse(nextUpSectionParts(f.marketFailed.copy(pricing = true)).marketFailed)
    }

    @Test fun nothingToSuggest() {
        assertEquals(NextUpParts(empty = true), nextUpSectionParts(f.empty))
    }

    @Test fun notConnectedOffersToConnectAfterTheRows() {
        val p = nextUpSectionParts(f.notConnected)
        assertEquals(listOf(f.jobs, f.goal), p.rows)
        assertEquals("Connect Decxus to see your next moves", p.connect)
        assertFalse(p.empty)
        // The picks need the pilot linked: no pricing skeleton nor failure hint while they can't come.
        assertEquals(NextUpParts(connect = "Connect Decxus to see your next moves"), nextUpSectionParts(f.notConnected.copy(steps = emptyList(), market = NextUpMarket.Loading)))
        assertFalse(nextUpSectionParts(f.notConnected.copy(market = NextUpMarket.Failed)).marketFailed)
        assertEquals("Connect a pilot to see your next moves", nextUpSectionParts(NextUpState(connected = false, loaded = true)).connect)
    }
}
