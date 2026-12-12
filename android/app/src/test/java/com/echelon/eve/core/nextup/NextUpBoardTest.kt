package com.echelon.eve.core.nextup

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board loads only while a screen watches it, once per burst of changes, and keeps its list when a load fails. */
@OptIn(ExperimentalCoroutinesApi::class)
class NextUpBoardTest {
    // The board runs in backgroundScope, and advanceUntilIdle doesn't wait for background work: step the clock past
    // the board's settle delay instead.
    private fun TestScope.settle() { runCurrent(); advanceTimeBy(1_000); runCurrent() }

    private val row = NextUpStep(kind = "alert", label = "Jobs", title = "Deliver 1 finished job", why = "Fiofka can collect the output.", button = "Open jobs")

    @Test fun loadsOnlyWhileWatched() = runTest {
        val board = NextUpBoard(backgroundScope)
        var loads = 0
        board.install { loads++; NextUpState(listOf(row), loaded = true) }
        board.refresh()
        settle()
        assertEquals(0, loads)
        assertFalse(board.state.value.loaded)

        val watcher = backgroundScope.launch { board.state.collect {} }
        settle()
        assertEquals(1, loads)
        assertEquals(listOf(row), board.state.value.steps)

        // Watched again with nothing changed: no second load.
        watcher.cancel(); settle()
        backgroundScope.launch { board.state.collect {} }
        settle()
        assertEquals(1, loads)
    }

    @Test fun aBurstOfChangesLoadsOnce() = runTest {
        val board = NextUpBoard(backgroundScope)
        var loads = 0
        backgroundScope.launch { board.state.collect {} }
        board.install { loads++; NextUpState(loaded = true) }
        repeat(5) { board.refresh() }
        settle()
        assertEquals(1, loads)
        board.refresh(); settle()
        assertEquals(2, loads)
    }

    @Test fun aFailedLoadKeepsTheList() = runTest {
        val board = NextUpBoard(backgroundScope)
        var fail = false
        backgroundScope.launch { board.state.collect {} }
        board.install { if (fail) error("bridge down") else NextUpState(listOf(row), loaded = true) }
        settle()
        fail = true
        board.refresh(); settle()
        assertTrue(board.state.value.loaded)
        assertEquals(listOf(row), board.state.value.steps)
        // A later failure keeps the list as it was, market included.
        assertEquals(NextUpMarket.Loading, board.state.value.market)
    }

    @Test fun aFirstFailureStillEndsTheLoading() = runTest {
        val board = NextUpBoard(backgroundScope)
        backgroundScope.launch { board.state.collect {} }
        board.install { error("bridge down") }
        settle()
        assertTrue(board.state.value.loaded)
        assertEquals(NextUpMarket.Failed, board.state.value.market)
        assertEquals(emptyList<NextUpStep>(), board.state.value.steps)
    }
}
