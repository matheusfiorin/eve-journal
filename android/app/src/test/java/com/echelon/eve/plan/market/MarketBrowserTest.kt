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
}
