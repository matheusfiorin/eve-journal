package com.echelon.eve.fly.widgets

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.timers.MIN
import com.echelon.eve.fly.timers.SEC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimerWidgetFaceTest {
    private val now = 1_795_000_000_000L
    private val me = Pilot.Fiofka
    private val mate = Pilot.Decxus

    @Test fun withNobodyFlyingItSaysWhatToDo() {
        val f = timerWidgetFace(emptyList(), null, now)
        assertEquals("Timers", f.title)
        assertEquals("Open Echelon and choose who is flying", f.state)
        assertEquals(TimerWidgetAction.None, f.action)
        assertNull(f.endsAt)
    }

    @Test fun withNothingGoingItOffersTheMiningCycleAtTheLastLength() {
        val old = WingTimer("m", "mining", "Mining cycle", now - 10 * MIN, 150 * SEC, owner = me.id)
        val f = timerWidgetFace(listOf(old), me, now)
        assertEquals("Mining cycle", f.title)
        assertEquals("No timer running", f.state)
        assertEquals("2:30", f.time)
        assertEquals(TimerWidgetAction.StartCycle, f.action)
        assertNull(f.endsAt)
        assertNull(f.progress)
        // A first cycle starts at the kind's default (3 minutes).
        assertEquals("3:00", timerWidgetFace(emptyList(), me, now).time)
    }

    @Test fun theNextTimerToEndIsShownBigWithPauseForItsOwner() {
        val sleeper = WingTimer("s", "sleeper", "Sleeper gas", now - 5 * MIN, 15 * MIN, owner = me.id)
        val despawn = WingTimer("d", "despawn", "Wreck", now - MIN, 2 * 60 * MIN, owner = me.id)
        val f = timerWidgetFace(listOf(despawn, sleeper), me, now)
        assertEquals("Sleeper gas", f.title)
        assertEquals("Running", f.state)
        assertEquals(now + 10 * MIN, f.endsAt)
        assertEquals(1 / 3f, f.progress!!, 0.001f)
        assertEquals("+1", f.more)
        assertEquals(TimerWidgetAction.Pause, f.action)
        assertEquals("s", f.timerId)
    }

    @Test fun theWingmatesTimerIsNamedAndTheButtonStartsYourMiningCycle() {
        val theirs = WingTimer("g", "gas", "Ghost site", now - 12 * MIN, 20 * MIN, owner = mate.id)
        val f = timerWidgetFace(listOf(theirs), me, now)
        assertEquals("Ghost site", f.title)
        assertEquals("Decxus · Running", f.state)
        // Only the owner may pause it: the one button is the pilot's own next mining cycle, as on the Cockpit widget.
        assertEquals(TimerWidgetAction.StartCycle, f.action)
        assertEquals("", f.more)
    }

    @Test fun yourOwnRunningTimerWinsOverTheWingmatesSoonerOne() {
        val theirs = WingTimer("g", "gas", "Ghost site", now - 19 * MIN, 20 * MIN, owner = mate.id)
        val mine = WingTimer("s", "sleeper", "Sleeper gas", now - 5 * MIN, 15 * MIN, owner = me.id)
        val f = timerWidgetFace(listOf(theirs, mine), me, now)
        assertEquals("Sleeper gas", f.title)
        assertEquals(TimerWidgetAction.Pause, f.action)
        assertEquals("+1", f.more)
    }

    @Test fun aPausedTimerHoldsItsTimeAndOffersResume() {
        val paused = WingTimer("p", "generic", "", now - 10 * MIN, 15 * MIN, pausedAt = now - 2 * MIN, owner = me.id)
        val f = timerWidgetFace(listOf(paused), me, now)
        assertEquals("Timer", f.title) // a blank label takes the kind's title
        assertEquals("Paused", f.state)
        assertNull(f.endsAt)
        assertEquals("7:00", f.time)
        assertEquals(true, f.paused)
        assertNull(f.progress)
        assertEquals(TimerWidgetAction.Resume, f.action)
    }

    @Test fun yourPausedTimerKeepsResumeInReachAndFinishedOnesDoNotCount() {
        val paused = WingTimer("p", "generic", "Paused one", now - 10 * MIN, 15 * MIN, pausedAt = now - 9 * MIN, owner = me.id)
        val running = WingTimer("r", "cyno", "Cyno", now - MIN, 10 * MIN, owner = mate.id)
        val done = WingTimer("x", "mining", "Mining cycle", now - 10 * MIN, MIN, owner = me.id)
        val f = timerWidgetFace(listOf(paused, running, done), me, now)
        assertEquals("Paused one", f.title)
        assertEquals(TimerWidgetAction.Resume, f.action)
        assertEquals("+1", f.more)
        // With your own running too, that one is shown.
        val mine = WingTimer("m", "mining", "Mining cycle", now - MIN, 3 * MIN, owner = me.id)
        assertEquals("m", timerWidgetFace(listOf(paused, running, mine), me, now).timerId)
    }
}
