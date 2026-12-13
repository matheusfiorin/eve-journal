package com.echelon.eve.fly.cockpit

import com.echelon.eve.core.nextup.NextUpMarket
import com.echelon.eve.core.nextup.NextUpOpen
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.core.nextup.NextUpStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Rows as the website's nextup.js words them, for the Cockpit's one line. */
object NextUpLineFixtures {
    val jobs = NextUpStep(kind = "alert", label = "Jobs", title = "Deliver 1 finished job", why = "Fiofka can collect the output and start the next run.",
        figure = "1", note = "ready", button = "Open jobs", open = NextUpOpen("Pilot", "jobs"))
    val industry = NextUpStep(kind = "passive", act = "industry", label = "Industry", title = "Start Hobgoblin I",
        why = "4.1M ISK to start, pays back in 1.3 days, and it builds while you fly.", figure = "+12.4M", note = "ISK/day",
        button = "Plan the build", open = NextUpOpen("Plan", "industry"))
    val training = NextUpStep(kind = "alert", label = "Training", title = "Queue more skills", why = "Your queue runs out in 5h.",
        button = "Open training", open = NextUpOpen("Pilot", "skills"))
    val goal = NextUpStep(kind = "together", label = "Goal", title = "Buy the hull", why = "Next step toward “Get a Retriever”, due 2026-12-20.",
        figure = "1/2", note = "steps done", button = "Open goals", open = NextUpOpen("Plan", "goals"))
    val state = NextUpState(steps = listOf(jobs, industry, goal), pricing = true, market = NextUpMarket.Ready, connected = true, pilot = "Fiofka", loaded = true)
}

class NextUpLineTest {
    private val f = NextUpLineFixtures

    @Test fun showsTheFirstRow() {
        assertEquals(f.jobs, cockpitNextUp(f.state))
    }

    @Test fun hidesBeforeTheFirstAnswer() {
        assertNull(cockpitNextUp(NextUpState()))
        assertNull(cockpitNextUp(f.state.copy(loaded = false)))
    }

    @Test fun hidesWhenNotConnected() {
        assertNull(cockpitNextUp(f.state.copy(connected = false)))
    }

    @Test fun hidesWithNothingToSuggest() {
        assertNull(cockpitNextUp(f.state.copy(steps = emptyList())))
        // Market still loading and no row ready yet: no skeleton on the Cockpit, the line just isn't there.
        assertNull(cockpitNextUp(f.state.copy(steps = emptyList(), pricing = false, market = NextUpMarket.Loading)))
        assertNull(cockpitNextUp(f.state.copy(steps = emptyList(), pricing = false, market = NextUpMarket.Failed)))
    }

    @Test fun showsAMarketFreeRowWhileTheMarketLoads() {
        val loading = f.state.copy(steps = listOf(f.training, f.jobs), pricing = false, market = NextUpMarket.Loading)
        assertEquals(f.training, cockpitNextUp(loading))
    }

    @Test fun readsAsOneLine() {
        assertEquals("Next up. Deliver 1 finished job. 1 ready. Open jobs", nextUpLineSpoken(f.jobs))
        assertEquals("Next up. Start Hobgoblin I. +12.4M ISK per day. Plan the build", nextUpLineSpoken(f.industry))
        assertEquals("Next up. Buy the hull. 1 of 2 steps done. Open goals", nextUpLineSpoken(f.goal))
        assertEquals("Next up. Queue more skills. Open training", nextUpLineSpoken(f.training))
    }
}
