package com.echelon.eve.plan.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the Market screen reads from: the route wires these to [MarketPrices]; tests pass fakes. */
class MarketSource(
    val catalog: suspend () -> MarketCatalog,
    val quotes: suspend (type: Long) -> Map<String, Result<HubQuote>>,
    /** Drops what is cached for an item, so Refresh reads new orders rather than the five-minute copy. */
    val forget: (type: Long) -> Unit = {},
    /** The last month of trading for an item in a hub's region. */
    val history: suspend (hub: MarketHub, type: Long) -> HistorySummary = { _, _ -> throw UnsupportedOperationException() },
)

/** A page of the Market screen: the top-level groups, one group, or one item. */
sealed interface MarketPage {
    val title: String
    data object Groups : MarketPage { override val title = "Market" }
    data class Group(val id: Int, override val title: String) : MarketPage
    data class Item(val id: Long, override val title: String) : MarketPage
}

/** An item's price at one hub: still reading, read, or not read (with why). */
sealed interface QuoteState {
    data object Loading : QuoteState
    data class Ready(val quote: HubQuote) : QuoteState
    data class Failed(val note: String) : QuoteState
}

/** An item's last month at one hub's region: still reading, read, or not read. */
sealed interface HistoryState {
    data object Loading : HistoryState
    data class Ready(val summary: HistorySummary) : HistoryState
    data object Failed : HistoryState
}

data class MarketUi(
    val catalog: MarketCatalog? = null,
    val loading: Boolean = false,
    val note: String? = null,
    val stack: List<MarketPage> = listOf(MarketPage.Groups),
    val query: String = "",
    val hits: List<CatalogItem> = emptyList(),
    val quotes: Map<Long, Map<String, QuoteState>> = emptyMap(),
    val history: Map<Long, Map<String, HistoryState>> = emptyMap(),
    val hubs: List<MarketHub> = MarketHub.ALL,
) {
    val page: MarketPage get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
    val inSearch: Boolean get() = query.trim().length >= MIN_QUERY
    companion object { const val MIN_QUERY = 2 }
}

/**
 * The Market screen's navigation: the catalog read once, a back stack of pages (groups, a group, an item) and a
 * search over the catalog that waits [searchDelayMillis] after the last keystroke. Opening an item reads its quotes at
 * every hub, side by side. Plain coroutines, tested on the JVM (MarketBrowserTest).
 */
class MarketBrowser(
    private val source: MarketSource,
    private val scope: CoroutineScope,
    private val searchDelayMillis: Long = 150,
    /** Where a search scans the catalog: off the main thread, since the scope is the screen's. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _ui = MutableStateFlow(MarketUi())
    val ui: StateFlow<MarketUi> = _ui.asStateFlow()
    private var searchJob: Job? = null

    /** Reads the catalog unless it is already here or being read. */
    fun start() {
        // Decided from the state, set and cleared in single updates, not from whether the last read's job has ended.
        if (_ui.value.catalog != null || _ui.value.loading) return
        _ui.update { it.copy(loading = true, note = null) }
        scope.launch {
            val got = try { source.catalog() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            _ui.update { s ->
                s.copy(
                    catalog = got ?: s.catalog, loading = false,
                    note = if (got == null) "The market list didn’t load. Check the connection and try again." else null,
                    // An item opened from a link before the list came in gets its real name.
                    stack = if (got == null) s.stack else s.stack.map { p -> if (p is MarketPage.Item) got.item(p.id)?.let { i -> p.copy(title = i.name) } ?: p else p },
                )
            }
            if (got != null && _ui.value.query.isNotEmpty()) search(_ui.value.query)
        }
    }

    fun retry() = start()

    fun openGroup(g: CatalogGroup) = push(MarketPage.Group(g.id, g.name))

    fun openItem(item: CatalogItem) {
        clearSearch()
        push(MarketPage.Item(item.id, item.name))
    }

    /** Opens an item by its type id (a link from another screen); the name comes from the catalog when it is in. */
    fun openItem(id: Long, fallbackName: String = "Item") = push(MarketPage.Item(id, _ui.value.catalog?.item(id)?.name ?: fallbackName))

    fun popTo(index: Int) {
        val stack = _ui.value.stack
        if (index !in stack.indices || index == stack.lastIndex) return
        _ui.update { it.copy(stack = stack.take(index + 1)) }
    }

    /** One step back: out of search first, then up the stack. False when there was nowhere to go. */
    fun back(): Boolean {
        val ui = _ui.value
        if (ui.query.isNotEmpty()) { clearSearch(); return true }
        if (!ui.canGoBack) return false
        popTo(ui.stack.lastIndex - 1)
        return true
    }

    fun search(query: String) {
        _ui.update { it.copy(query = query) }
        searchJob?.cancel()
        val catalog = _ui.value.catalog
        if (query.trim().length < MarketUi.MIN_QUERY || catalog == null) { _ui.update { it.copy(hits = emptyList()) }; return }
        searchJob = scope.launch {
            delay(searchDelayMillis)
            val hits = withContext(compute) { catalog.search(query) }
            _ui.update { if (it.query == query) it.copy(hits = hits) else it }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _ui.update { it.copy(query = "", hits = emptyList()) }
    }

    /** Reads the item's quotes again (after a failure, or to see new orders), and any history that failed. */
    fun refresh(id: Long) {
        source.forget(id)
        loadQuotes(id, force = true)
        loadHistory(id)
    }

    /** Reads each hub's history once per item: it only changes once a day, so it isn't read again while the screen lives. A failed hub is read again on the next open or Refresh. */
    private fun loadHistory(id: Long) {
        val held = _ui.value.history[id].orEmpty()
        val hubs = _ui.value.hubs.filter { h -> held[h.key].let { it == null || it == HistoryState.Failed } }
        if (hubs.isEmpty()) return
        _ui.update { it.copy(history = it.history + (id to (it.history[id].orEmpty() + hubs.associate { h -> h.key to HistoryState.Loading }))) }
        hubs.forEach { hub ->
            scope.launch {
                val got = try { HistoryState.Ready(source.history(hub, id)) } catch (e: CancellationException) { throw e } catch (_: Exception) { HistoryState.Failed }
                _ui.update { it.copy(history = it.history + (id to (it.history[id].orEmpty() + (hub.key to got)))) }
            }
        }
    }

    private fun push(page: MarketPage) {
        val current = _ui.value.page
        if (current == page || (current is MarketPage.Item && page is MarketPage.Item && current.id == page.id)) return
        _ui.update { it.copy(stack = it.stack + page) }
        if (page is MarketPage.Item) { loadQuotes(page.id, force = false); loadHistory(page.id) }
    }

    private fun loadQuotes(id: Long, force: Boolean) {
        val held = _ui.value.quotes[id]
        if (!force && held != null && held.values.none { it is QuoteState.Failed }) return
        if (held?.values?.any { it is QuoteState.Loading } == true) return
        val hubs = _ui.value.hubs
        _ui.update { it.copy(quotes = it.quotes + (id to hubs.associate { h -> h.key to QuoteState.Loading })) }
        scope.launch {
            val got = try { source.quotes(id) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }
            val states = hubs.associate { h ->
                h.key to (got[h.key]?.fold({ QuoteState.Ready(it) }, { QuoteState.Failed("EVE did not answer for ${h.label}.") }) ?: QuoteState.Failed("EVE did not answer for ${h.label}."))
            }
            _ui.update { it.copy(quotes = it.quotes + (id to states)) }
        }
    }
}
