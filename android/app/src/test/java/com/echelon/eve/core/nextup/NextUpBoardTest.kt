package com.echelon.eve.core.nextup

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board loads only while a screen watches it, once per burst of changes, and keeps its list when a load fails. */
@OptIn(ExperimentalCoroutinesApi::class)
class NextUpBoardTest {
    private val row = NextUpStep(kind = "alert", label = "Jobs", title = "Deliver 1 finished job", why = "Fiofka can collect the output.", button = "Open jobs")

    @Test fun loadsOnlyWhileWatched() = runTest {
        val board = NextUpBoard(backgroundScope)
        var loads = 0
        board.install { loads++; NextUpState(listOf(row), loaded = true) }
        board.refresh()
        advanceUntilIdle()
        assertEquals(0, loads)
        assertFalse(board.state.value.loaded)

        val watcher = backgroundScope.launch { board.state.collect {} }
        advanceUntilIdle()
        assertEquals(1, loads)
        assertEquals(listOf(row), board.state.value.steps)

        // Watched again with nothing changed: no second load.
        watcher.cancel(); advanceUntilIdle()
        backgroundScope.launch { board.state.collect {} }
        advanceUntilIdle()
        assertEquals(1, loads)
    }

    @Test fun aBurstOfChangesLoadsOnce() = runTest {
        val board = NextUpBoard(backgroundScope)
        var loads = 0
        backgroundScope.launch { board.state.collect {} }
        board.install { loads++; NextUpState(loaded = true) }
        repeat(5) { board.refresh() }
        advanceUntilIdle()
        assertEquals(1, loads)
        board.refresh(); advanceUntilIdle()
        assertEquals(2, loads)
    }

    @Test fun aFailedLoadKeepsTheList() = runTest {
        val board = NextUpBoard(backgroundScope)
        var fail = false
        backgroundScope.launch { board.state.collect {} }
        board.install { if (fail) error("bridge down") else NextUpState(listOf(row), loaded = true) }
        advanceUntilIdle()
        fail = true
        board.refresh(); advanceUntilIdle()
        assertTrue(board.state.value.loaded)
        assertEquals(listOf(row), board.state.value.steps)
        // A later failure keeps the list as it was, market included.
        assertEquals(NextUpMarket.Loading, board.state.value.market)
    }

    @Test fun aFirstFailureStillEndsTheLoading() = runTest {
        val board = NextUpBoard(backgroundScope)
        backgroundScope.launch { board.state.collect {} }
        board.install { error("bridge down") }
        advanceUntilIdle()
        assertTrue(board.state.value.loaded)
        assertEquals(NextUpMarket.Failed, board.state.value.market)
        assertEquals(emptyList<NextUpStep>(), board.state.value.steps)
    }
}
