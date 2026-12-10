package com.echelon.eve.core.logbook

import com.echelon.eve.core.model.Pilot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The Logbook as the app starts it: a saved change goes out once the typing stops, and the app's refresh syncs it. */
class LogbooksTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun aSavedChangeSyncsOnItsOwnAndTheAppsRefreshPulls() = runBlocking {
        val server = FakeJournal()
        val store = LogbookStore(tmp.root, TestBridge.calls, Ticks()::now, Ids("local")::next)
        val sync = LogbookSync(store, TestBridge.calls, server, { if (it == FIO) T_FIO else null }, { Pilot.Fiofka }, Ticks()::now, Ids("copy")::next)
        val refreshers = mutableListOf<suspend () -> Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            Logbook(store, sync).start(scope) { refreshers += it }
            assertEquals(1, refreshers.size)
            store.save(null, fields("Written on the phone"))
            withTimeout(10_000) { while (server.record("local-1") == null) delay(20) }
            assertEquals("Written on the phone", server.record("local-1")!!.text("title"))
            assertTrue(server.log.contains("push Fiofka 1"))
            // The website writes; the app's refresh (start, back from the background, pull-to-refresh) brings it down.
            server.write(FIO, entryJson("web-1", "Written on the website"))
            refreshers.single()()
            assertTrue(store.state.value.entries.any { it.title == "Written on the website" })
        } finally {
            scope.cancel()
        }
    }
}
