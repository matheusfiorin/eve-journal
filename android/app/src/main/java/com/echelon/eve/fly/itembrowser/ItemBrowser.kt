package com.echelon.eve.fly.itembrowser

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The item browser's navigation: a back stack of pages over one [ItemCatalog], loading each page the first time it
 * is opened and keeping it while the screen lives (the catalog keeps the data for the process). Search waits
 * [searchDelayMillis] after the last keystroke so typing a name asks EVE once. Plain coroutines and no Android, so
 * the whole flow (open, back, search, a failed read and its retry) is tested on the JVM.
 */
class ItemBrowser(
    private val catalog: ItemCatalog,
    private val scope: CoroutineScope,
    private val searchDelayMillis: Long = 300,
) {
    private val _ui = MutableStateFlow(ItemBrowserUi())
    val ui: StateFlow<ItemBrowserUi> = _ui.asStateFlow()
    private var searchJob: Job? = null
    private var loadJob: Job? = null

    /** Loads the root (the categories) unless it is already there. */
    fun start() {
        if (_ui.value.categories == null) load(ItemPage.Categories)
    }

    fun setTrained(trained: Map<Long, Int>) = _ui.update { it.copy(trained = trained) }

    fun openCategory(c: Category) = push(ItemPage.Groups(c.id, c.name))
    fun openGroup(g: Group) = push(ItemPage.Items(g.id, g.name))
    fun openItem(id: Long, name: String) = push(ItemPage.Detail(id, name))

    /** Opens a search result and leaves search. */
    fun open(hit: SearchHit) {
        clearSearch()
        when (hit.kind) {
            HitKind.Category -> push(ItemPage.Groups(hit.id.toInt(), hit.name))
            HitKind.Group -> push(ItemPage.Items(hit.id.toInt(), hit.name))
            HitKind.Item -> push(ItemPage.Detail(hit.id, hit.name))
        }
    }

    /** Jumps back to a page already on the stack (a tapped breadcrumb). */
    fun popTo(index: Int) {
        val stack = _ui.value.stack
        if (index !in stack.indices || index == stack.lastIndex) return
        loadJob?.cancel()
        _ui.update { it.copy(stack = stack.take(index + 1), loading = false, note = null) }
        if (!loaded(_ui.value, _ui.value.page)) load(_ui.value.page)
    }

    /** One step back: out of search first, then up the stack. False when there was nowhere to go (leave the screen). */
    fun back(): Boolean {
        val ui = _ui.value
        if (ui.query.isNotEmpty()) { clearSearch(); return true }
        if (!ui.canGoBack) return false
        popTo(ui.stack.lastIndex - 1)
        return true
    }

    /** Reads the current page again after a failure. */
    fun retry() = load(_ui.value.page)

    fun search(query: String) {
        _ui.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _ui.update { it.copy(hits = emptyList(), searching = false) }
            return
        }
        searchJob = scope.launch {
            _ui.update { it.copy(searching = true) }
            delay(searchDelayMillis)
            val hits = runCatching { catalog.search(query) }.getOrDefault(emptyList())
            _ui.update { if (it.query == query) it.copy(hits = hits, searching = false) else it }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _ui.update { it.copy(query = "", hits = emptyList(), searching = false) }
    }

    private fun push(page: ItemPage) {
        if (_ui.value.page == page) return
        _ui.update { it.copy(stack = it.stack + page, note = null) }
        load(page)
    }

    private fun loaded(ui: ItemBrowserUi, page: ItemPage): Boolean = when (page) {
        ItemPage.Categories -> ui.categories != null
        is ItemPage.Groups -> page.categoryId in ui.groups
        is ItemPage.Items -> page.groupId in ui.items
        is ItemPage.Detail -> page.typeId in ui.details
    }

    private fun load(page: ItemPage) {
        if (loaded(_ui.value, page)) { _ui.update { it.copy(loading = false, note = null) }; return }
        loadJob?.cancel()
        _ui.update { it.copy(loading = true, note = null) }
        loadJob = scope.launch {
            val failed = try {
                when (page) {
                    ItemPage.Categories -> catalog.categories()?.let { got -> _ui.update { it.copy(categories = got) } }
                    is ItemPage.Groups -> catalog.groupsOf(page.categoryId)?.let { got -> _ui.update { it.copy(groups = it.groups + (page.categoryId to got)) } }
                    is ItemPage.Items -> catalog.itemsOf(page.groupId)?.let { got -> _ui.update { it.copy(items = it.items + (page.groupId to got)) } }
                    is ItemPage.Detail -> catalog.detail(page.typeId)?.let { got -> _ui.update { it.copy(details = it.details + (page.typeId to got)) } }
                } == null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                true
            }
            _ui.update {
                if (it.page != page) it
                else it.copy(loading = false, note = if (failed) "EVE did not answer for ${page.title}. Check the connection and try again." else null)
            }
        }
    }
}
