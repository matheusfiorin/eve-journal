package com.echelon.eve.plan.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingListTest {
    @Test fun theListIsStoredAsTextAndReadBack() {
        val lines = listOf(ShoppingLine(27102, 5), ShoppingLine(34, 1000))
        assertEquals("27102:5;34:1000", ShoppingStore.encode(lines))
        assertEquals(lines, ShoppingStore.decode(ShoppingStore.encode(lines)))
        assertEquals(emptyList<ShoppingLine>(), ShoppingStore.decode(null))
        assertEquals(emptyList<ShoppingLine>(), ShoppingStore.decode(""))
    }

    @Test fun brokenEntriesAreSkippedAndATypeIsKeptOnce() {
        val got = ShoppingStore.decode("27102:5;oops;34:0;-1:4;35:x;27102:9;36:99999999999")
        assertEquals(listOf(ShoppingLine(27102, 5), ShoppingLine(36, ShoppingStore.MAX_UNITS)), got)
    }

    @Test fun aFillTakesTheCheapestOrdersFirst() {
        // 14 at 2.48M, then 6 of the 30 at 2.55M; the buy order is not something to buy from.
        val fill = HubFill.of(MarketFixtures.jitaHighwallBook, 20)
        assertEquals(20, fill.filled)
        assertEquals(14 * 2_480_000.0 + 6 * 2_550_000.0, fill.cost, 0.01)
        assertEquals(0, fill.short)
    }

    @Test fun aHubWithTooFewUnitsSaysHowManyItHas() {
        val fill = HubFill.of(MarketFixtures.theraHighwallBook, 5)
        assertEquals(2, fill.filled)
        assertEquals(3, fill.short)
        assertEquals(7_800_000.0, fill.cost, 0.01)
        assertTrue(HubFill.of(MarketFixtures.theraTritaniumBook, 10).notSold)
    }

    @Test fun aBookKeepsOnlyTheHubsSellOrders() {
        val book = HubBook.of(MarketHub.JITA, listOf(
            MarketOrder(1, false, 10.0, 5, 60003760, 30000142), MarketOrder(2, false, 9.0, 5, 60008494, 30002187),
            MarketOrder(3, true, 11.0, 5, 60003760, 30000142), MarketOrder(4, false, 8.0, 5, 60003760, 30000142),
        ), at = 0)
        assertEquals(listOf(4L, 1L), book.sells.map { it.id })
    }

    @Test fun eachHubsTotalNamesWhatItCannotSupply() {
        val jita = HubTotal.of(MarketHub.JITA, MarketFixtures.list, MarketFixtures.books)
        assertTrue(jita.complete)
        assertEquals(5 * 2_480_000.0 + 1000 * 3.95 + 1_100_000.0, jita.cost, 0.01)

        val thera = HubTotal.of(MarketHub.THERA, MarketFixtures.list, MarketFixtures.books)
        assertFalse(thera.complete)
        assertEquals(7_800_000.0, thera.cost, 0.01)
        assertEquals(listOf(27102L), thera.short.map { it.first.type })
        assertEquals(listOf(34L), thera.notSold.map { it.type })
        assertEquals(listOf(27100L), thera.failed.map { it.type })
    }

    @Test fun anItemNotReadYetCountsAsReading() {
        val t = HubTotal.of(MarketHub.JITA, MarketFixtures.list + ShoppingLine(35, 10), MarketFixtures.books)
        assertEquals(1, t.loading)
        assertFalse(t.complete)
    }

    @Test fun theCheaperHubIsNamedOnlyWhenBothPricedEverything() {
        val books = MarketFixtures.books.mapValues { (_, m) -> m + ("thera" to m.getValue("jita").let { s -> (s as BookState.Ready).copy(book = s.book.copy(hub = MarketHub.THERA, sells = s.book.sells.map { it.copy(price = it.price * 2) })) }) }
        val totals = MarketHub.ALL.map { HubTotal.of(it, MarketFixtures.list, books) }
        assertEquals("Jita 4-4 is 50% cheaper than Thera for the whole list.", cheaperLine(totals))
        assertNull(cheaperLine(MarketHub.ALL.map { HubTotal.of(it, MarketFixtures.list, MarketFixtures.books) }))
    }

    @Test fun aLineSaysWhatEachHubCharges() {
        val line = ShoppingLine(27102, 5)
        assertEquals("Jita 4-4 12.4M", lineCost(MarketHub.JITA, line, BookState.Ready(MarketFixtures.jitaHighwallBook)))
        assertEquals("Thera 7.8M for 2", lineCost(MarketHub.THERA, line, BookState.Ready(MarketFixtures.theraHighwallBook)))
        assertEquals("Thera not sold", lineCost(MarketHub.THERA, ShoppingLine(34, 1), BookState.Ready(MarketFixtures.theraTritaniumBook)))
        assertEquals("Thera not loaded", lineCost(MarketHub.THERA, line, BookState.Failed))
        assertEquals("Jita 4-4 …", lineCost(MarketHub.JITA, line, null))
    }
}
