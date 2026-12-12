package com.echelon.eve.nav.search

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Whether the solar systems are in the index yet: they come with the market's universe document. [Missing] is not
 * asked for yet, [Loading] is on its way (so opening the box doesn't ask again), [Unavailable] is a failed load.
 */
enum class SystemsStatus { Ready, Missing, Loading, Unavailable }

/**
 * What the box shows: [results] are for [query], and [systems] says whether a line about systems goes at the end.
 * [systems] is null only before the first ranking, when nothing is known yet (so a screen shows no line rather than a
 * wrong one).
 */
data class SearchState(
    val query: String = "",
    val results: SearchResults = SearchResults("", emptyList(), emptyList()),
    val systems: SystemsStatus? = null,
)

/**
 * The search box's state, with no Android in it so it is tested on the JVM (the screen wraps it in a ViewModel).
 * [items] is the index (screens, actions and, once the market is in, systems); every change to it, to the recents,
 * to the query or to [systems] ranks again, so systems arriving while a query is typed show up under it.
 *
 * Ranking ~28,000 entries (8,000 systems, 20,000 market items) takes milliseconds, so it runs on [compute] and has no debounce; inputs that arrive
 * while a ranking runs are merged, so only the newest is ranked next.
 *
 * [state] runs for as long as [scope] lives, so give the session the scope of the search screen's own ViewModel, not
 * one that lives with the app. Saving a pick also runs in [scope], so it outlives the screen that the pick closes.
 */
class SearchSession(
    private val scope: CoroutineScope,
    items: Flow<List<SearchItem>>,
    private val systems: Flow<SystemsStatus>,
    private val recents: RecentsStore,
    /** The market refresh. open() calls it at most once per session, and only when systems are Missing or Unavailable. */
    private val loadSystems: suspend () -> Unit,
    compute: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _query = MutableStateFlow("")
    /** The text as typed, at once; the field binds to this, since [state] follows a ranking later. */
    val query: StateFlow<String> = _query.asStateFlow()
    private val loadStarted = AtomicBoolean(false)

    private class Inputs(val items: List<SearchItem>, val recents: List<String>, val query: String, val systems: SystemsStatus)

    val state: StateFlow<SearchState> = combine(items, recents.recents, _query, systems) { i, r, q, s -> Inputs(i, r, q, s) }
        .conflate()
        .map { SearchState(it.query, Search.rank(it.query, it.items, it.recents), it.systems) }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, SearchState())

    fun setQuery(q: String) { _query.value = q }

    /**
     * The box opened: it starts empty, and if the systems aren't in yet it asks for them once (as the website's
     * openPalette does). A failed load is not an error here: the systems flow reports it as Unavailable, and this
     * session doesn't ask again (the next session, or the app's own market refresh, does).
     */
    fun open() {
        _query.value = ""
        if (loadStarted.get()) return
        scope.launch {
            // Read the status itself, not state.value, which may not have caught up yet right after the session starts.
            val status = systems.first()
            if (status == SystemsStatus.Ready || status == SystemsStatus.Loading || !loadStarted.compareAndSet(false, true)) return@launch
            try {
                loadSystems()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The status flow shows the failure; the session goes on with screens and actions.
            }
        }
    }

    /**
     * Opening a result puts it first in the recents. It is saved in the session's scope, not the caller's, because
     * opening a result closes the box and the screen's scope with it.
     */
    fun pick(item: SearchItem) { save { recents.remember(item.id) } }

    fun clearRecents() { save { recents.clear() } }

    // Recents are a convenience: a store that fails leaves them as they were and the search goes on.
    private fun save(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }
}
