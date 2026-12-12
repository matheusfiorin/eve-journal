package com.echelon.eve.plan.market

import kotlin.math.roundToInt

/** Which hub sells an item cheaper, and by how much (a percent of the dearer price). */
data class Cheaper(val hub: MarketHub, val other: MarketHub, val percent: Int)

/**
 * Plain judgements the item page shows over its numbers, kept apart so they are tested on the JVM (MarketInsightsTest).
 */
object MarketInsights {
    /** At most this many orders on both sides together, or under one unit traded a day, reads as a thin market. */
    const val THIN_ORDERS = 2
    const val THIN_DAILY_UNITS = 1.0

    /**
     * A market where the price on screen may not hold: few orders, or almost nothing traded in the last month. A hub with
     * no orders at all already says so on its own, so it isn't called thin.
     */
    fun thin(quote: HubQuote?, history: HistorySummary?): Boolean =
        (quote != null && !quote.empty && quote.sellOrders + quote.buyOrders <= THIN_ORDERS) ||
            (history != null && (quote == null || !quote.empty) && history.dailyVolume30 < THIN_DAILY_UNITS)

    /** The hub with the lower best sell price, when both have one and they differ by at least 1%. */
    fun cheaper(quotes: List<HubQuote>): Cheaper? {
        val priced = quotes.filter { it.bestSell != null }
        if (priced.size < 2) return null
        val low = priced.minBy { it.bestSell!! }; val high = priced.maxBy { it.bestSell!! }
        val percent = ((1 - low.bestSell!! / high.bestSell!!) * 100).roundToInt()
        return if (percent < 1) null else Cheaper(low.hub, high.hub, percent)
    }
}
