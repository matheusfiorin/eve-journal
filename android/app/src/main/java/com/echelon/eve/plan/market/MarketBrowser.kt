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
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Where the Market screen reads from: the route wires these to [MarketPrices]; tests pass fakes. */
class MarketSource(
    val catalog: suspend () -> MarketCatalog,
    val quotes: suspend (type: Long) -> Map<String, Result<HubQuote>>,
    /** Drops what is cached for an item, so Refresh reads new orders rather than the five-minute copy. */
    val forget: (type: Long) -> Unit = {},
    /** The last month of trading for an item in a hub's region. */
    val history: suspend (hub: MarketHub, type: Long) -> HistorySummary = { _, _ -> throw UnsupportedOperationException() },
    /** An item's sell orders at every hub, for the shopping list's totals. */
    val books: suspend (type: Long) -> Map<String, Result<HubBook>> = { throw UnsupportedOperationException() },
)

/** A page of the Market screen: the top-level groups, one group, one item, or the shopping list. */
sealed interface MarketPage {
    val title: String
    data object Groups : MarketPage { override val title = "Market" }
    data class Group(val id: Int, override val title: String) : MarketPage
    data class Item(val id: Long, override val title: String) : MarketPage
    data object ShoppingList : MarketPage { override val title = "Shopping list" }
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
    val list: List<ShoppingLine> = emptyList(),
    /** Sell orders per item and hub, read for the shopping list. */
    val books: Map<Long, Map<String, BookState>> = emptyMap(),
) {
    fun onList(type: Long): ShoppingLine? = list.firstOrNull { it.type == type }
    val listFull: Boolean get() = list.size >= ShoppingStore.MAX_LINES

    val page: MarketPage get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
    val inSearch: Boolean get() = query.trim().length >= MIN_QUERY
    companion object { const val MIN_QUERY = 2 }
}

/**
 * The Market screen's navigation: the catalog read once, a back stack of pages (groups, a group, an item) and a
 * search over the catalog that waits [searchDelayMillis] after the last keystroke. Opening an item reads its quotes at
 * every hub, side by side. The shopping list is kept in [store]; opening it reads each item's sell orders at every
 * hub, a few items at a time. Plain coroutines, tested on the JVM (MarketBrowserTest).
 */
class MarketBrowser(
    private val source: MarketSource,
    private val scope: CoroutineScope,
    private val searchDelayMillis: Long = 150,
    /** Where a search scans the catalog: off the main thread, since the scope is the screen's. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    private val store: ShoppingStore = ShoppingStore.Memory(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _ui = MutableStateFlow(MarketUi(list = store.read()))
    private val bookReads = Semaphore(BOOK_READS)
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

    /** Opens the shopping list; when it is already in the stack (an item opened from it), goes back to it instead. */
    fun openList() {
        clearSearch()
        val at = _ui.value.stack.indexOf(MarketPage.ShoppingList)
        if (at >= 0) popTo(at) else push(MarketPage.ShoppingList)
    }

    /**
     * Puts [type] on the shopping list with [units], or changes the units of the line already there. A full list takes
     * no new item. On the list page, the item's orders are read if they aren't here yet.
     */
    fun setUnits(type: Long, units: Long) {
        val u = units.coerceIn(1, ShoppingStore.MAX_UNITS)
        edit { lines ->
            when {
                lines.any { it.type == type } -> lines.map { if (it.type == type) it.copy(units = u) else it }
                lines.size >= ShoppingStore.MAX_LINES -> lines
                else -> lines + ShoppingLine(type, u)
            }
        }
        if (_ui.value.page == MarketPage.ShoppingList) loadBooks(listOf(type), force = false)
    }

    fun add(type: Long) { if (_ui.value.onList(type) == null) setUnits(type, 1) }

    fun remove(type: Long) = edit { lines -> lines.filterNot { it.type == type } }

    /** Reads every item on the list again, from ESI rather than the five-minute copy. */
    fun refreshList() {
        val types = _ui.value.list.map { it.type }
        types.forEach(source.forget)
        loadBooks(types, force = true)
    }

    private fun edit(change: (List<ShoppingLine>) -> List<ShoppingLine>) {
        val next = _ui.updateAndGet { it.copy(list = change(it.list)) }.list
        store.write(next)
    }

    fun popTo(index: Int) {
        val stack = _ui.value.stack
        if (index !in stack.indices || index == stack.lastIndex) return
        _ui.update { it.copy(stack = stack.take(index + 1)) }
        // Back on the list: an item added on the way (from its prices) is read now.
        if (stack[index] == MarketPage.ShoppingList) loadBooks(_ui.value.list.map { it.type }, force = false)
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
        if (page == MarketPage.ShoppingList) loadBooks(_ui.value.list.map { it.type }, force = false)
    }

    /**
     * Reads each item's sell orders at every hub. One being read is left alone; one read within the order cache's five
     * minutes is kept unless [force]; a failed or older one is read again.
     */
    private fun loadBooks(types: List<Long>, force: Boolean) {
        val held = _ui.value.books
        val todo = types.distinct().filter { t ->
            val states = held[t]
            when {
                states != null && states.values.any { it == BookState.Loading } -> false
                force -> true
                else -> states == null || states.values.any { it == BookState.Failed || (it is BookState.Ready && now() - it.book.at >= MarketPrices.ORDER_TTL) }
            }
        }
        if (todo.isEmpty()) return
        val hubs = _ui.value.hubs
        _ui.update { it.copy(books = it.books + todo.associateWith { hubs.associate { h -> h.key to BookState.Loading } }) }
        todo.forEach { type ->
            scope.launch {
                val got = bookReads.withPermit { try { source.books(type) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() } }
                val states = hubs.associate { h -> h.key to (got[h.key]?.getOrNull()?.let { BookState.Ready(it) } ?: BookState.Failed) }
                _ui.update { it.copy(books = it.books + (type to states)) }
            }
        }
    }

    private companion object {
        /** Items whose orders are read at once: each is one or two ESI calls, and ESI limits errors per minute. */
        const val BOOK_READS = 4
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
