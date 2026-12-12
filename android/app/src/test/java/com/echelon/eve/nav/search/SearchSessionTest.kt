package com.echelon.eve.nav.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The session runs in backgroundScope, whose work advanceUntilIdle() does not wait for; runCurrent() runs it, and
// nothing here is delayed, so that is all of it.
@OptIn(ExperimentalCoroutinesApi::class)
class SearchSessionTest {
    private fun screen(label: String) = SearchItem(SearchKind.Screen, SearchTarget.Screen("Plan", label.lowercase()), label, "Plan")
    private fun action(label: String) = SearchItem(SearchKind.Action, SearchTarget.Action(label.lowercase()), label)
    private fun system(id: Long, label: String) = SearchItem(SearchKind.System, SearchTarget.System(id), label, "The Forge", 0.9)

    private val mine = screen("Mine")
    private val timers = screen("Timers")
    private val refresh = action("Refresh EVE data")
    private val jita = system(30000142, "Jita")
    private val base = listOf(mine, timers, refresh)

    private class Rig(val items: MutableStateFlow<List<SearchItem>>, val systems: MutableStateFlow<SystemsStatus>, val recents: MemoryRecentsStore, val session: SearchSession, val loads: () -> Int)

    /** A session on the test's own scheduler, so runCurrent() runs every ranking. */
    private fun TestScope.rig(
        items: List<SearchItem> = base,
        systems: SystemsStatus = SystemsStatus.Ready,
        recents: List<String> = emptyList(),
        load: suspend () -> Unit = {},
        store: RecentsStore? = null,
    ): Rig {
        val i = MutableStateFlow(items); val s = MutableStateFlow(systems); val r = MemoryRecentsStore(recents)
        var loads = 0
        val session = SearchSession(backgroundScope, i, s, store ?: r, { loads++; load() }, StandardTestDispatcher(testScheduler))
        return Rig(i, s, r, session, { loads })
    }

    private fun Rig.labels() = session.state.value.results.all.map { it.label }

    @Test fun anEmptyQueryShowsTheRecentsFirst() = runTest {
        val rig = rig(recents = listOf(refresh.id, timers.id))
        runCurrent()
        val results = rig.session.state.value.results
        assertEquals(listOf("Refresh EVE data", "Timers"), results.recent.map { it.label })
        assertEquals(listOf("Mine"), results.items.map { it.label })
    }

    @Test fun aQueryRanksTheItems() = runTest {
        val rig = rig(items = base + jita)
        rig.session.setQuery("ti")
        runCurrent()
        assertEquals("ti", rig.session.state.value.query)
        assertEquals(listOf("Timers"), rig.labels().take(1))
        assertTrue(rig.session.state.value.results.recent.isEmpty())
    }

    @Test fun systemsArrivingRankTheCurrentQueryAgain() = runTest {
        val rig = rig(systems = SystemsStatus.Loading)
        rig.session.setQuery("jita")
        runCurrent()
        assertTrue(rig.session.state.value.results.isEmpty)
        assertEquals(SystemsStatus.Loading, rig.session.state.value.systems)

        rig.items.value = base + jita
        rig.systems.value = SystemsStatus.Ready
        runCurrent()
        assertEquals(listOf("Jita"), rig.labels())
        assertEquals(SystemsStatus.Ready, rig.session.state.value.systems)
    }

    @Test fun theSystemsStatusPassesThrough() = runTest {
        val rig = rig(systems = SystemsStatus.Loading)
        runCurrent()
        assertEquals(SystemsStatus.Loading, rig.session.state.value.systems)
        rig.systems.value = SystemsStatus.Unavailable
        runCurrent()
        assertEquals(SystemsStatus.Unavailable, rig.session.state.value.systems)
    }

    @Test fun pickPutsTheItemFirstInTheRecents() = runTest {
        val rig = rig(recents = listOf(timers.id))
        rig.session.pick(mine)
        runCurrent()
        assertEquals(listOf("Mine", "Timers"), rig.session.state.value.results.recent.map { it.label })
    }

    @Test fun clearRecentsEmptiesThem() = runTest {
        val rig = rig(recents = listOf(timers.id, mine.id))
        rig.session.clearRecents()
        runCurrent()
        assertTrue(rig.session.state.value.results.recent.isEmpty())
        assertEquals(listOf("Mine", "Timers", "Refresh EVE data"), rig.labels())
    }

    @Test fun openClearsTheQuery() = runTest {
        val rig = rig()
        rig.session.setQuery("mine")
        runCurrent()
        rig.session.open()
        runCurrent()
        assertEquals("", rig.session.query.value)
        assertEquals("", rig.session.state.value.query)
    }

    @Test fun openLoadsTheSystemsOnceEvenWhenOpenedTwice() = runTest {
        val rig = rig(systems = SystemsStatus.Unavailable)
        rig.session.open()
        rig.session.open()
        runCurrent()
        rig.session.open()
        runCurrent()
        assertEquals(1, rig.loads())
    }

    @Test fun openDoesNotLoadWhenTheSystemsAreReady() = runTest {
        val rig = rig(systems = SystemsStatus.Ready)
        rig.session.open()
        runCurrent()
        assertEquals(0, rig.loads())
    }

    @Test fun aFailingLoadLeavesTheSessionWorking() = runTest {
        val rig = rig(systems = SystemsStatus.Missing, load = { error("offline") })
        rig.session.open()
        runCurrent()
        assertEquals(1, rig.loads())
        rig.systems.value = SystemsStatus.Unavailable
        rig.session.setQuery("mine")
        runCurrent()
        assertEquals(listOf("Mine"), rig.labels())
        assertEquals(SystemsStatus.Unavailable, rig.session.state.value.systems)
    }

    @Test fun openLoadsWhenTheSystemsWereNeverAskedFor() = runTest {
        val rig = rig(systems = SystemsStatus.Missing)
        rig.session.open()
        runCurrent()
        assertEquals(1, rig.loads())
    }

    @Test fun openDoesNotAskAgainWhileTheSystemsAreLoading() = runTest {
        val rig = rig(systems = SystemsStatus.Loading)
        rig.session.open()
        runCurrent()
        assertEquals(0, rig.loads())
    }

    @Test fun beforeTheFirstRankingNothingIsSaidAboutSystems() = runTest {
        val rig = rig(systems = SystemsStatus.Missing)
        assertEquals(null, rig.session.state.value.systems)
        runCurrent()
        assertEquals(SystemsStatus.Missing, rig.session.state.value.systems)
    }

    @Test fun openingWhileLoadingThenAfterAFailureLoadsOnce() = runTest {
        val rig = rig(systems = SystemsStatus.Loading)
        rig.session.open()
        runCurrent()
        assertEquals(0, rig.loads())
        rig.systems.value = SystemsStatus.Unavailable
        rig.session.open()
        runCurrent()
        rig.session.open()
        runCurrent()
        assertEquals(1, rig.loads())
    }

    @Test fun aPickIsSavedEvenWhenTheCallerIsGone() = runTest {
        val rig = rig()
        val caller = TestScope(testScheduler)
        caller.launch { rig.session.pick(mine) }
        caller.testScheduler.runCurrent()
        caller.cancel()
        runCurrent()
        assertEquals(listOf("Mine"), rig.session.state.value.results.recent.map { it.label })
    }

    @Test fun aStoreThatFailsLeavesTheSearchWorking() = runTest {
        val broken = object : RecentsStore {
            override val recents = MutableStateFlow(listOf("screen:Plan/timers"))
            override suspend fun remember(id: String) = throw java.io.IOException("disk full")
            override suspend fun clear() = throw java.io.IOException("disk full")
        }
        val rig = rig(store = broken)
        rig.session.pick(mine)
        rig.session.clearRecents()
        rig.session.setQuery("mi")
        runCurrent()
        assertEquals(listOf("Mine"), rig.labels())
        rig.session.setQuery("")
        runCurrent()
        assertEquals(listOf("Timers"), rig.session.state.value.results.recent.map { it.label })
    }
}
