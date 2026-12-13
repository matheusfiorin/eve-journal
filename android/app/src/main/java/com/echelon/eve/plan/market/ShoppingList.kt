package com.echelon.eve.plan.market

import android.content.Context

/** One item on the shopping list: its type id and how many units the pilot wants. */
data class ShoppingLine(val type: Long, val units: Long)

/**
 * Where the shopping list is kept between visits. Lines keep the order they were added in; adding an item already on
 * the list changes its units. Plain and synchronous, like the gas timer's last choice (GasChoice).
 */
interface ShoppingStore {
    fun read(): List<ShoppingLine>
    fun write(lines: List<ShoppingLine>)

    class Memory(private var lines: List<ShoppingLine> = emptyList()) : ShoppingStore {
        override fun read() = lines
        override fun write(lines: List<ShoppingLine>) { this.lines = lines }
    }

    /** Kept in the app's own SharedPreferences as "type:units;type:units". */
    class Shared(context: Context) : ShoppingStore {
        private val sp = context.getSharedPreferences("market", Context.MODE_PRIVATE)
        override fun read() = decode(sp.getString("list", null))
        override fun write(lines: List<ShoppingLine>) { sp.edit().putString("list", encode(lines)).apply() }
    }

    companion object {
        /** More than anyone hauls; it also keeps a mistyped quantity from overflowing a total. */
        const val MAX_UNITS = 1_000_000_000L
        /** A long list reads one book per item and hub; this keeps it to a list someone shops from. */
        const val MAX_LINES = 50

        fun encode(lines: List<ShoppingLine>): String = lines.joinToString(";") { "${it.type}:${it.units}" }

        /** Reads what [encode] wrote; a broken entry is skipped, and a type is kept once (its first entry). */
        fun decode(text: String?): List<ShoppingLine> = text.orEmpty().split(';').mapNotNull { part ->
            val (type, units) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val t = type.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val u = units.toLongOrNull()?.takeIf { it > 0 }?.coerceAtMost(MAX_UNITS) ?: return@mapNotNull null
            ShoppingLine(t, u)
        }.distinctBy { it.type }.take(MAX_LINES)
    }
}

/** The sell orders for an item at one hub, cheapest first: what buying there would draw from. */
data class HubBook(val hub: MarketHub, val sells: List<MarketOrder>, val at: Long) {
    companion object {
        fun of(hub: MarketHub, orders: List<MarketOrder>, at: Long) =
            HubBook(hub, orders.filter { !it.buy && hub.holds(it) && it.volume > 0 && it.price > 0 }.sortedBy { it.price }, at)
    }
}

/** What buying [units] at a hub costs: the cheapest sell orders taken in turn until the units are bought or the orders run out. */
data class HubFill(val hub: MarketHub, val units: Long, val filled: Long, val cost: Double) {
    val short: Long get() = units - filled
    val notSold: Boolean get() = filled == 0L

    companion object {
        fun of(book: HubBook, units: Long): HubFill {
            var left = units; var cost = 0.0
            for (o in book.sells) {
                if (left <= 0) break
                val take = minOf(left, o.volume)
                cost += take * o.price
                left -= take
            }
            return HubFill(book.hub, units, units - left, cost)
        }
    }
}

/** An item's sell orders at one hub: still reading, read, or not read. */
sealed interface BookState {
    data object Loading : BookState
    data class Ready(val book: HubBook) : BookState
    data object Failed : BookState
}

/**
 * The whole list bought at one hub. [cost] adds what each item costs for the units the hub has; the items it can't fully
 * supply are named, so a total never passes for more than it is. [complete] means every item was read and fully bought.
 */
data class HubTotal(
    val hub: MarketHub,
    val cost: Double,
    val short: List<Pair<ShoppingLine, HubFill>>,
    val notSold: List<ShoppingLine>,
    val failed: List<ShoppingLine>,
    val loading: Int,
) {
    val complete: Boolean get() = loading == 0 && short.isEmpty() && notSold.isEmpty() && failed.isEmpty()

    companion object {
        fun of(hub: MarketHub, lines: List<ShoppingLine>, books: Map<Long, Map<String, BookState>>): HubTotal {
            var cost = 0.0; var loading = 0
            val short = ArrayList<Pair<ShoppingLine, HubFill>>(); val notSold = ArrayList<ShoppingLine>(); val failed = ArrayList<ShoppingLine>()
            lines.forEach { line ->
                when (val state = books[line.type]?.get(hub.key) ?: BookState.Loading) {
                    BookState.Loading -> loading++
                    BookState.Failed -> failed += line
                    is BookState.Ready -> {
                        val fill = HubFill.of(state.book, line.units)
                        if (fill.notSold) notSold += line
                        else { cost += fill.cost; if (fill.short > 0) short += line to fill }
                    }
                }
            }
            return HubTotal(hub, cost, short, notSold, failed, loading)
        }
    }
}
