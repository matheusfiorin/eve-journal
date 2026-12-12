package com.echelon.eve.plan.market

import kotlin.math.roundToInt

/** Which hub sells an item cheaper, and by how much (a percent of the dearer price). */
data class Cheaper(val hub: MarketHub, val other: MarketHub, val percent: Int)

/**
 * Plain judgements the item page shows over its numbers, kept apart so they are tested on the JVM (MarketInsightsTest).
 */
object MarketInsights {
    /** At most this many orders on both sides together, or under one unit traded a day, reads as a thin market. At
     * Jita the orders are the 4-4 station's and the trading is The Forge's, so the rule leans towards calling it busy. */
    const val THIN_ORDERS = 2
    const val THIN_DAILY_UNITS = 1.0

    /**
     * A market where the price on screen may not hold: few orders, or almost nothing traded in the last month. Judged
     * only once the prices are read; a hub with no orders at all already says so on its own, so it isn't called thin.
     */
    fun thin(quote: HubQuote?, history: HistorySummary?): Boolean {
        if (quote == null || quote.empty) return false
        return quote.sellOrders + quote.buyOrders <= THIN_ORDERS || (history != null && history.dailyVolume30 < THIN_DAILY_UNITS)
    }

    /** The hub with the lower best sell price, when both have one and they differ by at least 1%. */
    fun cheaper(quotes: List<HubQuote>): Cheaper? {
        val priced = quotes.filter { it.bestSell != null }
        if (priced.size < 2) return null
        val low = priced.minBy { it.bestSell!! }; val high = priced.maxBy { it.bestSell!! }
        val share = 1 - low.bestSell!! / high.bestSell!!
        return if (share < .01) null else Cheaper(low.hub, high.hub, (share * 100).roundToInt())
    }
}
