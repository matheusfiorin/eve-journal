package com.echelon.eve.plan.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MarketBrowserTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() = scope.cancel()

    private val quoteCalls = AtomicInteger()
    private val forgotten = java.util.concurrent.CopyOnWriteArrayList<Long>()
    private val historyCalls = AtomicInteger()
    private fun source(catalogFails: Boolean = false, theraFails: Boolean = false) = MarketSource(
        catalog = { if (catalogFails) throw IllegalStateException("offline") else MarketFixtures.catalog },
        quotes = { _ ->
            quoteCalls.incrementAndGet()
            mapOf("jita" to Result.success(MarketFixtures.jita), "thera" to if (theraFails) Result.failure(IllegalStateException("ESI 503")) else Result.success(MarketFixtures.thera))
        },
        forget = { forgotten += it },
        history = { hub, _ -> historyCalls.incrementAndGet(); if (hub == MarketHub.THERA) { if (theraFails) throw IllegalStateException("ESI 503") else MarketFixtures.theraHistory } else MarketFixtures.jitaHistory },
    )

    private suspend fun MarketBrowser.settle(check: (MarketUi) -> Boolean): MarketUi = withTimeout(5_000) { ui.first { check(it) } }

    @Test fun browsesGroupsToAnItemAndReadsBothHubs() = runBlocking {
        val b = MarketBrowser(source(), scope, searchDelayMillis = 0)
        b.start()
        val ready = b.settle { it.catalog != null }
        assertNull(ready.note)
        val catalog = ready.catalog!!
        b.openGroup(catalog.roots().first { it.name == "Implants & Boosters" })
        b.openGroup(catalog.subgroups(27).single())
        b.openGroup(catalog.subgroups(532).first { it.name == "Hardwiring" })
        b.openGroup(catalog.subgroups(1505).single())
        b.openItem(MarketFixtures.highwall)
        val item = b.settle { s -> s.quotes[27102L]?.values?.none { it is QuoteState.Loading } == true }
        assertEquals(listOf("Market", "Implants & Boosters", "Implants", "Hardwiring", "Industry Implants", MarketFixtures.highwall.name), item.stack.map { it.title })
        assertEquals(QuoteState.Ready(MarketFixtures.jita), item.quotes.getValue(27102L)["jita"])
        assertEquals(QuoteState.Ready(MarketFixtures.thera), item.quotes.getValue(27102L)["thera"])

        // Back up one page, then into the item again: its quotes are kept, not read again.
        assertTrue(b.back())
        b.openItem(MarketFixtures.highwall)
        assertEquals(1, quoteCalls.get())
        b.popTo(0)
        assertEquals(listOf(MarketPage.Groups), b.ui.value.stack)
        assertFalse(b.back())
    }

    @Test fun searchFindsAnItemAndBackLeavesSearchFirst() = runBlocking {
        val b = MarketBrowser(source(), scope, searchDelayMillis = 0)
        b.start(); b.settle { it.catalog != null }
        b.search("h")
        assertFalse(b.ui.value.inSearch)
        b.search("mx-1003")
        val found = b.settle { it.hits.isNotEmpty() }
        assertEquals(listOf(27102L), found.hits.map { it.id })
        assertTrue(b.back())
        assertEquals("", b.ui.value.query)
        b.search("tritan")
        b.settle { it.hits.isNotEmpty() }
        b.openItem(b.ui.value.hits.single())
        assertEquals("", b.ui.value.query)
        assertEquals(MarketPage.Item(34, "Tritanium"), b.ui.value.page)
    }

    @Test fun aFailedHubShowsWhyAndRefreshReadsAgain() = runBlocking {
        val b = MarketBrowser(source(theraFails = true), scope, searchDelayMillis = 0)
        b.start(); b.settle { it.catalog != null }
        b.openItem(MarketFixtures.highwall)
        val read = b.settle { s -> s.quotes[27102L]?.values?.none { it is QuoteState.Loading } == true }
        assertTrue(read.quotes.getValue(27102L)["jita"] is QuoteState.Ready)
        assertEquals(QuoteState.Failed("EVE did not answer for Thera."), read.quotes.getValue(27102L)["thera"])
        b.refresh(27102L)
        b.settle { s -> quoteCalls.get() == 2 && s.quotes[27102L]?.values?.none { it is QuoteState.Loading } == true }
        assertEquals(2, quoteCalls.get())
        // Refresh drops the cached orders first, so it reads new ones.
        assertEquals(listOf(27102L), forgotten.toList())
    }

    @Test fun historyIsReadOncePerHubAndAFailedHubAgainOnRefresh() = runBlocking {
        val b = MarketBrowser(source(theraFails = true), scope, searchDelayMillis = 0)
        b.start(); b.settle { it.catalog != null }
        b.openItem(MarketFixtures.highwall)
        val read = b.settle { s -> s.history[27102L]?.let { h -> h.size == 2 && h.values.none { it == HistoryState.Loading } } == true }
        assertEquals(HistoryState.Ready(MarketFixtures.jitaHistory), read.history.getValue(27102L)["jita"])
        assertEquals(HistoryState.Failed, read.history.getValue(27102L)["thera"])
        assertEquals(2, historyCalls.get())
        b.refresh(27102L)
        b.settle { s -> historyCalls.get() >= 3 && s.history[27102L]?.values?.none { it == HistoryState.Loading } == true }
        // Only Thera, which failed, was read again.
        assertEquals(3, historyCalls.get())
    }

    @Test fun aFailedCatalogSaysSoAndRetryLoadsIt() = runBlocking {
        var fail = true
        val gate = CompletableDeferred<Unit>()
        val b = MarketBrowser(MarketSource(catalog = { if (fail) throw IllegalStateException("offline") else { gate.await(); MarketFixtures.catalog } }, quotes = { emptyMap() }), scope, searchDelayMillis = 0)
        b.start()
        val failed = b.settle { !it.loading && it.note != null }
        assertNull(failed.catalog)
        fail = false
        b.retry()
        assertTrue(b.ui.value.loading)
        gate.complete(Unit)
        val ok = b.settle { it.catalog != null }
        assertNull(ok.note)
    }

    @Test fun aLinkOpensAnItemBeforeTheListLoads() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val b = MarketBrowser(MarketSource(catalog = { gate.await(); MarketFixtures.catalog }, quotes = { mapOf("jita" to Result.success(MarketFixtures.jita)) }), scope, searchDelayMillis = 0)
        b.start()
        b.openItem(34, "Item")
        assertEquals(MarketPage.Item(34, "Item"), b.ui.value.page)
        // A hub the source didn't answer for is a failure, not a quote that never arrives.
        val read = b.settle { s -> s.quotes[34L]?.values?.none { it is QuoteState.Loading } == true }
        assertTrue(read.quotes.getValue(34L)["thera"] is QuoteState.Failed)
        gate.complete(Unit)
        // Once the list is in, the page takes the item's real name, and opening the same item again stacks nothing.
        val named = b.settle { it.catalog != null }
        assertEquals(MarketPage.Item(34, "Tritanium"), named.page)
        b.openItem(MarketFixtures.catalog.item(34)!!)
        assertEquals(2, b.ui.value.stack.size)
    }

    private val bookCalls = java.util.concurrent.CopyOnWriteArrayList<Long>()
    private fun listSource(theraFails: Boolean = false) = MarketSource(
        catalog = { MarketFixtures.catalog }, quotes = { emptyMap() }, forget = { forgotten += it },
        books = { type ->
            bookCalls += type
            val held = MarketFixtures.books[type].orEmpty()
            MarketHub.ALL.associate { h ->
                val state = held[h.key]
                h.key to if (theraFails && h == MarketHub.THERA || state !is BookState.Ready) Result.failure(IllegalStateException("ESI 503")) else Result.success(state.book)
            }
        },
    )

    @Test fun anItemAddedFromItsPricesIsKeptAndItsUnitsChange() = runBlocking {
        val store = ShoppingStore.Memory()
        val b = MarketBrowser(listSource(), scope, searchDelayMillis = 0, store = store)
        b.add(27102)
        b.add(27102)
        assertEquals(listOf(ShoppingLine(27102, 1)), store.read())
        b.setUnits(27102, 5)
        b.setUnits(34, 1000)
        assertEquals(listOf(ShoppingLine(27102, 5), ShoppingLine(34, 1000)), store.read())
        b.setUnits(34, 0)
        assertEquals(1L, b.ui.value.onList(34)?.units)
        b.remove(27102)
        assertEquals(listOf(ShoppingLine(34, 1)), store.read())
        assertEquals(store.read(), b.ui.value.list)

        // A new browser (the screen opened again) starts from what was stored.
        val again = MarketBrowser(listSource(), scope, searchDelayMillis = 0, store = store)
        assertEquals(listOf(ShoppingLine(34, 1)), again.ui.value.list)
    }

    @Test fun aFullListTakesNoNewItem() = runBlocking {
        val store = ShoppingStore.Memory((1L..ShoppingStore.MAX_LINES).map { ShoppingLine(it, 1) })
        val b = MarketBrowser(listSource(), scope, searchDelayMillis = 0, store = store)
        assertTrue(b.ui.value.listFull)
        b.add(27102)
        assertNull(b.ui.value.onList(27102))
        b.setUnits(1, 7)
        assertEquals(7L, b.ui.value.onList(1)?.units)
    }

    @Test fun openingTheListReadsEachItemOnceAndRefreshReadsAgain() = runBlocking {
        val b = MarketBrowser(listSource(theraFails = true), scope, searchDelayMillis = 0, store = ShoppingStore.Memory(MarketFixtures.list))
        b.start()
        b.settle { it.catalog != null }
        b.openList()
        assertEquals(MarketPage.ShoppingList, b.ui.value.page)
        fun done(s: MarketUi) = s.list.all { l -> s.books[l.type]?.values?.none { it == BookState.Loading } == true }
        val read = b.settle(::done)
        assertEquals(BookState.Ready(MarketFixtures.jitaHighwallBook), read.books.getValue(27102L)["jita"])
        assertEquals(BookState.Failed, read.books.getValue(27102L)["thera"])
        assertEquals(3, bookCalls.size)

        // Back to the groups and in again: Thera failed, so each item is read again; then nothing more.
        assertTrue(b.back())
        b.openList()
        b.settle { done(it) && bookCalls.size == 6 }
        // An item added while the list is open is read straight away.
        b.setUnits(35, 10)
        b.settle { done(it) && bookCalls.size == 7 }

        b.refreshList()
        b.settle { done(it) && bookCalls.size == 11 }
        assertEquals(listOf(27102L, 34L, 27100L, 35L), forgotten.toList())
    }

    @Test fun anItemAddedOnTheWayIsReadBackOnTheListAndTheListIsNotStackedTwice() = runBlocking {
        // Books read "now" stay fresh, so only the new item is read when the list comes back.
        val fresh = MarketSource(catalog = { MarketFixtures.catalog }, quotes = { emptyMap() }, books = { type ->
            bookCalls += type
            MarketHub.ALL.associate { h -> h.key to Result.success(HubBook(h, emptyList(), MarketFixtures.READ)) }
        })
        val b = MarketBrowser(fresh, scope, searchDelayMillis = 0, store = ShoppingStore.Memory(listOf(ShoppingLine(34, 1))), now = { MarketFixtures.READ })
        b.start()
        b.settle { it.catalog != null }
        b.openList()
        fun done(s: MarketUi) = s.list.all { l -> s.books[l.type]?.values?.none { it == BookState.Loading } == true }
        b.settle(::done)
        b.openItem(MarketFixtures.highwall)
        b.add(27102)
        b.openList()
        assertEquals(listOf(MarketPage.Groups, MarketPage.ShoppingList), b.ui.value.stack)
        b.settle { done(it) && bookCalls.size == 2 }
        assertEquals(listOf(34L, 27102L), bookCalls.toList())

        b.openItem(MarketFixtures.highwall)
        assertTrue(b.back())
        assertEquals(MarketPage.ShoppingList, b.ui.value.page)
        assertEquals(2, bookCalls.size)
    }
}
