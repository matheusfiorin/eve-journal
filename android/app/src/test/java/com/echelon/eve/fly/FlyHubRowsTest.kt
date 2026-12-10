package com.echelon.eve.fly

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.cockpit.CockpitFixtures
import com.echelon.eve.fly.cockpit.cockpitRow
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerFixtures
import com.echelon.eve.fly.timers.timersRow
import com.echelon.eve.fly.timers.title
import com.echelon.eve.fly.wing.SessionFixtures
import com.echelon.eve.fly.wing.wingRow
import com.echelon.eve.nav.RowLive
import com.echelon.eve.ui.components.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Fly hub's live rows: what the Cockpit, Timers and Wing rows say beside their titles. */
class FlyHubRowsTest {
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
