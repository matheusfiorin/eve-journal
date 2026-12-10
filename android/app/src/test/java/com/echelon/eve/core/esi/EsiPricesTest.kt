package com.echelon.eve.core.esi

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** markets/prices/ as the website reads it: average else adjusted, and at most one request an hour. */
class EsiPricesTest {
    private lateinit var server: MockWebServer
    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private val rows = """[{"type_id":34,"average_price":5.12,"adjusted_price":4.9},{"type_id":587,"adjusted_price":350000.5},
        {"type_id":11399,"average_price":0,"adjusted_price":120.0},{"type_id":44992},{"average_price":1.0}]"""

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() = server.close()

    @Test fun averageElseAdjustedAndTheAdjustedList() = runBlocking {
        server.enqueue(json(rows))
        val prices = EsiPrices(OkHttpClient(), server.url("/"))
        val got = prices.refresh()
        assertEquals(mapOf(34L to 5.12, 587L to 350000.5, 11399L to 120.0, 44992L to 0.0), got)
        assertEquals(got, prices.prices.value)
        assertEquals(mapOf(34L to 4.9, 587L to 350000.5, 11399L to 120.0, 44992L to 0.0), prices.adjusted.value)
        val request = server.takeRequest()
        assertEquals("/markets/prices/", request.url.encodedPath)
        assertEquals(EveNames.COMPAT, request.url.queryParameter("compatibility_date"))
    }

    @Test fun asksOnceAnHourUnlessForced() = runBlocking {
        var now = 1_000_000L
        server.enqueue(json(rows))
        val prices = EsiPrices(OkHttpClient(), server.url("/"), clock = { now })
        prices.refresh()
        now += EsiPrices.HOUR - 1
        assertEquals(5.12, prices.refresh()[34L]!!, 0.0)
        assertEquals(1, server.requestCount)
        now += 1
        server.enqueue(json("""[{"type_id":34,"average_price":6.0}]"""))
        assertEquals(mapOf(34L to 6.0), prices.refresh())
        assertEquals(2, server.requestCount)
        server.enqueue(json("""[{"type_id":34,"average_price":7.0}]"""))
        assertEquals(7.0, prices.refresh(force = true)[34L]!!, 0.0)
        assertEquals(3, server.requestCount)
    }

    @Test fun aFailureKeepsTheLastListAndRetriesNextTime() = runBlocking {
        server.enqueue(json("""{"error":"down"}""", code = 503))
        val prices = EsiPrices(OkHttpClient(), server.url("/"))
        assertTrue(prices.refresh().isEmpty())
        server.enqueue(json(rows))
        assertEquals(5.12, prices.refresh()[34L]!!, 0.0)
        server.enqueue(json("not json"))
        assertEquals(5.12, prices.refresh(force = true)[34L]!!, 0.0)
        assertEquals(3, server.requestCount)
    }
}
