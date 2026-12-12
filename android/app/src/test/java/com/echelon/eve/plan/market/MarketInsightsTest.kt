package com.echelon.eve.plan.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketInsightsTest {
    private fun quote(hub: MarketHub, sell: Double?, sells: Int = 5, buys: Int = 5) =
        HubQuote(hub, sell, null, if (sell == null) 0 else sells, buys, 10, 10, 10, 10, at = 0)

    @Test fun fewOrdersOrLittleTradingIsThin() {
        assertTrue(MarketInsights.thin(MarketFixtures.thera, null)) // one order
        assertFalse(MarketInsights.thin(MarketFixtures.jita, MarketFixtures.jitaHistory)) // three orders and a busy month
        assertTrue(MarketInsights.thin(quote(MarketHub.THERA, 1.0), MarketFixtures.theraHistory)) // enough orders, three units in a month
        assertFalse(MarketInsights.thin(null, MarketFixtures.theraHistory)) // not judged before the prices are read
        // No orders at all is said on its own, not as thin.
        assertFalse(MarketInsights.thin(MarketFixtures.theraEmpty, MarketFixtures.theraHistory))
        assertFalse(MarketInsights.thin(null, null))
    }

    @Test fun namesTheCheaperHubWhenItIsCheaperByAtLeastOnePercent() {
        val c = MarketInsights.cheaper(listOf(MarketFixtures.jita, MarketFixtures.thera))!!
        assertEquals(MarketHub.JITA, c.hub); assertEquals(MarketHub.THERA, c.other)
        assertEquals(36, c.percent) // 2.48M against 3.9M
        assertNull(MarketInsights.cheaper(listOf(quote(MarketHub.JITA, 100.0), quote(MarketHub.THERA, 100.5))))
        // 0.6% would round to 1%, but it is under the 1% bar.
        assertNull(MarketInsights.cheaper(listOf(quote(MarketHub.JITA, 99.4), quote(MarketHub.THERA, 100.0))))
        assertNull(MarketInsights.cheaper(listOf(MarketFixtures.jita, MarketFixtures.theraEmpty)))
        assertNull(MarketInsights.cheaper(listOf(MarketFixtures.jita)))
    }
}
