package com.echelon.eve.core.logbook

import com.echelon.eve.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.WeakHashMap

/**
 * The Logbook's store and its sync, joined up: each change saved on this phone syncs 1.5 s later, once the typing stops,
 * changes still waiting when the app starts go out then, and the app's own refresh (on start, back from the background,
 * pull-to-refresh, a pilot connecting) syncs the Logbook too.
 */
class Logbook(val store: LogbookStore, val sync: LogbookSync) {
    /** Loads the journal, then keeps the sync going in [scope]; [addRefresher] is the app's refresh (SyncCoordinator). */
    fun start(scope: CoroutineScope, addRefresher: (suspend () -> Unit) -> Unit): Logbook {
        addRefresher { sync.sync() }
        scope.launch {
            store.load()
            // The first value too: changes left waiting by the last run go out, and a save made before this line is not missed.
            store.changes.collect { sync.soon(scope) }
        }
        return this
    }
}

private val logbooks = WeakHashMap<AppContainer, Logbook>()

/** One Logbook per app, in the app's own files (`files/logbook.json`), started the first time something asks for it. */
val AppContainer.logbook: Logbook get() = synchronized(logbooks) {
    logbooks.getOrPut(this) {
        val calls = JournalCalls(planners)
        val store = LogbookStore(app.filesDir, calls)
        Logbook(store, LogbookSync(store, calls, EchelonJournalApi(api), tokens = sessions::token, flying = { selectedPilot.value }))
            .start(scope) { work -> sync.addRefresher(work) }
    }
}
