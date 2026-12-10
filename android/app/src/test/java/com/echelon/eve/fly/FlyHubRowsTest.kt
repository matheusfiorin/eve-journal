package com.echelon.eve.fly

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.cockpit.CockpitFixtures
import com.echelon.eve.fly.cockpit.cockpitRow
import com.echelon.eve.fly.cockpit.cockpitShortcuts
import com.echelon.eve.fly.cockpit.keepAwake
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerFixtures
import com.echelon.eve.fly.timers.timersRow
import com.echelon.eve.fly.timers.title
import com.echelon.eve.fly.wing.SessionFixtures
import com.echelon.eve.fly.wing.wingRow
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.FeatureRegistry
import com.echelon.eve.nav.RowLive
import com.echelon.eve.ui.components.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Fly tab's rows and shortcuts: the Cockpit is its home (the tab's root), with Timers, Wing and Current fit in a
 * strip above it; what the Cockpit, Timers and Wing rows say beside their titles where a row shows them; and when the
 * home keeps the screen on.
 */
class FlyHubRowsTest {
    @Test fun theHomesStripOpensTimersWingAndTheFitWithTheirState() {
        val rest = FeatureRegistry().entries(Destination.Fly)
        val idle = cockpitShortcuts(rest, running = 0, sessionRunning = false)
        assertEquals(listOf("timers" to "Timers", "wing" to "Wing", "fit" to "Current fit"), idle.map { it.key to it.title })
        assertTrue("nothing running: no count, no dot", idle.all { it.count == null && !it.live })
        val busy = cockpitShortcuts(rest, running = 3, sessionRunning = true)
        assertEquals(listOf(3, null, null), busy.map { it.count })
        assertEquals(listOf(false, true, false), busy.map { it.live })
    }

    @Test fun theHomeKeepsTheScreenOnOnlyWhileSomethingRuns() {
        assertFalse(keepAwake(0, null))
        assertTrue("a timer counting down", keepAwake(1, null))
        assertTrue("a wing session running", keepAwake(0, SessionFixtures.mid))
        assertFalse("an ended session", keepAwake(0, SessionFixtures.mid.copy(endedAt = SessionFixtures.mid.startedAt + 1)))
    }

    @Test fun theCockpitRowSaysWhereYouAreAndCountsDownTheNextTimer() {
        val now = CockpitFixtures.NOW
        val next = CockpitFixtures.timers[0]
        assertEquals(RowLive.countdown(next.endsAt, now, "Tama · in space"), cockpitRow(CockpitFixtures.me, next, now))
        assertEquals("Tama · docked", cockpitRow(CockpitFixtures.me.copy(dockedAt = "a structure"), null, now).supporting)
        // Nothing known yet: the row keeps its own summary and shows no value.
        assertEquals(RowLive(), cockpitRow(null, null, now))
    }

    @Test fun theTimersRowNamesTheNextEndAndHowManyRun() {
        val f = TimerFixtures
        val board = TimerBoard.of(f.timers, f.NOW)
        val next = board.next!!
        val row = timersRow(f.timers, f.NOW, f.systems)
        assertEquals("${next.title(f.systems)} · ${board.runningCount} running", row.supporting)
        assertEquals(RowLive.countdown(next.endsAt, f.NOW).value, row.value)
        assertEquals(RowLive(), timersRow(emptyList(), f.NOW, f.systems))
    }

    @Test fun theWingRowShowsTheSessionAndItsIsk() {
        val mid = wingRow(SessionFixtures.mid, Pilot.Fiofka)
        assertTrue(mid.supporting!!.startsWith("Gas huffing · 4 sites"))
        assertTrue(mid.value!!.endsWith(" ISK"))
        assertEquals(Tone.Ok, wingRow(SessionFixtures.reached, Pilot.Decxus).tone)
        assertEquals(RowLive(), wingRow(null, Pilot.Fiofka))
        assertEquals(RowLive(), wingRow(SessionFixtures.mid, null))
    }
}
