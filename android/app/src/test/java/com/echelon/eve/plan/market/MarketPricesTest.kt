package com.echelon.eve.plan.market

import com.echelon.eve.core.api.EchelonApi
import com.echelon.eve.core.cache.DiskConditionalCache
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val JITA_44 = 60003760L
private const val JITA = 30000142L
private const val PERIMETER_STATION = 60003466L

private fun esiOrder(id: Long, buy: Boolean, price: Double, volume: Long, location: Long, system: Long): JsonObject = buildJsonObject {
    put("order_id", id); put("is_buy_order", buy); put("price", price); put("volume_remain", volume)
    put("location_id", location); put("system_id", system); put("type_id", 34); put("range", "region")
}

private fun o(id: Long, buy: Boolean, price: Double, volume: Long, location: Long = JITA_44, system: Long = JITA) = MarketOrder(id, buy, price, volume, location, system)

class MarketPricesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun readsEsiOrdersAndSkipsBrokenOnes() {
        assertEquals(o(1, true, 4.5, 100), MarketPrices.order(esiOrder(1, true, 4.5, 100, JITA_44, JITA)))
        assertNull(MarketPrices.order(buildJsonObject { put("order_id", 2) }))
    }

    @Test fun jitaCountsOnlyTheCaldariNavyAssemblyPlant() {
        val q = HubQuote.of(MarketHub.JITA, listOf(
            o(1, false, 10.0, 5), o(2, false, 10.4, 7), o(3, false, 12.0, 100),
            o(4, false, 8.0, 1000, location = PERIMETER_STATION, system = 30000144), // a cheaper order outside 4-4 is left out
            o(5, true, 9.0, 20), o(6, true, 8.7, 30), o(7, true, 5.0, 999),
        ), at = 42)
        assertEquals(10.0, q.bestSell!!, 0.0); assertEquals(9.0, q.bestBuy!!, 0.0)
        assertEquals(3, q.sellOrders); assertEquals(3, q.buyOrders)
        assertEquals(112, q.sellUnits)
        // Within 5% of the best: 10.0 and 10.4 sell, 9.0 and 8.7 buy (8.55 is the floor).
        assertEquals(12, q.sellNearBest); assertEquals(50, q.buyNearBest)
        assertEquals(42, q.at)
        assertFalse(q.empty)
    }

    @Test fun theraCountsEveryStationInTheSystem() {
        val sanctuary = listOf(60015146L, 60015147L)
        val q = HubQuote.of(MarketHub.THERA, listOf(o(1, false, 20.0, 1, sanctuary[0], 31000005), o(2, false, 18.0, 2, sanctuary[1], 31000005), o(3, false, 1.0, 9, JITA_44, JITA)), at = 1)
        assertEquals(18.0, q.bestSell!!, 0.0)
        assertEquals(2, q.sellOrders)
        assertNull(q.bestBuy)
        assertEquals(0, q.buyNearBest)
    }

    @Test fun aHubWithNoOrdersIsEmpty() {
        val q = HubQuote.of(MarketHub.THERA, emptyList(), at = 1)
        assertTrue(q.empty); assertNull(q.bestSell); assertNull(q.bestBuy)
    }

    @Test fun historyAveragesOverCalendarDaysNotRows() {
        val rows = listOf(
            HistoryDay("2026-12-11", 10.0, 9.0, 11.0, 70, 5),
            HistoryDay("2026-12-01", 20.0, 19.0, 21.0, 30, 2),
            HistoryDay("2026-10-01", 99.0, 99.0, 99.0, 1000, 9), // older than 30 days: left out
        )
        val s = HistorySummary.of(rows, today = java.time.LocalDate.parse("2026-12-12"))
        assertEquals(2, s.days.size)
        assertEquals("2026-12-01", s.days.first().date)
        assertEquals(10.0, s.dailyVolume7, 1e-9) // 70 units over 7 days
        assertEquals(100 / 30.0, s.dailyVolume30, 1e-9)
        assertEquals((10.0 * 70 + 20.0 * 30) / 100, s.average30!!, 1e-9) // weighted by units
        assertNull(HistorySummary.of(emptyList()).average30)
        // An item that last traded months ago has no current month, however busy that old month was.
        val stale = HistorySummary.of(rows, today = java.time.LocalDate.parse("2027-03-01"))
        assertTrue(stale.days.isEmpty()); assertNull(stale.average30); assertEquals(0.0, stale.dailyVolume30, 0.0)
    }

    @Test fun readsEsiHistoryRows() {
        val d = MarketPrices.day(buildJsonObject { put("date", "2026-12-11"); put("average", 5.5); put("highest", 6); put("lowest", 5); put("volume", 1000); put("order_count", 40) })
        assertEquals(HistoryDay("2026-12-11", 5.5, 5.0, 6.0, 1000, 40), d)
        assertNull(MarketPrices.day(buildJsonObject { put("date", "2026-12-11") }))
    }

    @Test fun theCatalogRevalidatesWithItsEtag() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").addHeader("ETag", "\"c-v1\"").body("""{"version":"v1","groups":{},"types":[]}""").build())
            server.enqueue(MockResponse.Builder().code(304).addHeader("ETag", "\"c-v1\"").build())
            val api = EchelonApi(server.url("/").toString(), OkHttpClient(), DiskConditionalCache(tmp.newFolder("cond")))
            val first = api.marketCatalogText()
            assertTrue(first.changed)
            assertEquals("v1", MarketCatalog.parse(first.value)!!.version)
            val second = api.marketCatalogText()
            assertFalse(second.changed)
            assertEquals(first.value, second.value)
            assertEquals("/api/market/catalog", server.takeRequest().url.encodedPath)
            assertEquals("\"c-v1\"", server.takeRequest().headers["If-None-Match"])
            // Offline, the stored copy still serves the search.
            server.close()
            val offline = api.marketCatalogText()
            assertFalse(offline.changed)
            assertEquals(first.value, offline.value)
        } finally { server.close() }
    }
}
