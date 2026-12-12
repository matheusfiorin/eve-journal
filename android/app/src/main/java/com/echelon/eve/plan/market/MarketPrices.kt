package com.echelon.eve.plan.market

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.api.await
import com.echelon.eve.core.esi.EveNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

/**
 * A trade hub the Market screen prices items at. Jita counts only the orders in Jita IV - Moon 4 - Caldari Navy
 * Assembly Plant, the station people mean by "Jita price". Thera counts every order in the system: its four NPC stations
 * (The Sanctuary) are the whole market, since Upwell structures can't be anchored there, and its region holds Thera only.
 */
data class MarketHub(
    val key: String, val label: String, val region: Long, val station: Long? = null, val system: Long? = null,
    /** What the region's daily history covers, said beside it: ESI has history per region, not per station. */
    val historyScope: String = label,
) {
    fun holds(o: MarketOrder): Boolean = (station == null || o.location == station) && (system == null || o.system == system)

    companion object {
        val JITA = MarketHub("jita", "Jita 4-4", region = 10000002, station = 60003760, historyScope = "all of The Forge")
        val THERA = MarketHub("thera", "Thera", region = 11000031, system = 31000005)
        val ALL = listOf(JITA, THERA)
    }
}

/** One public market order (ESI markets/{region}/orders), the fields the Market screen reads. */
data class MarketOrder(val id: Long, val buy: Boolean, val price: Double, val volume: Long, val location: Long, val system: Long)

/**
 * What an item costs at a hub right now. Units "near the best price" are the units in orders within [NEAR] of the best
 * price, so a single cheap order of one unit doesn't pass for a market. A side with no orders has a null price.
 */
data class HubQuote(
    val hub: MarketHub,
    val bestSell: Double?, val bestBuy: Double?,
    val sellOrders: Int, val buyOrders: Int,
    val sellUnits: Long, val buyUnits: Long,
    val sellNearBest: Long, val buyNearBest: Long,
    val at: Long,
) {
    val empty: Boolean get() = sellOrders == 0 && buyOrders == 0

    companion object {
        const val NEAR = 0.05
        fun of(hub: MarketHub, orders: List<MarketOrder>, at: Long): HubQuote {
            val mine = orders.filter { hub.holds(it) && it.volume > 0 && it.price > 0 }
            val sells = mine.filter { !it.buy }; val buys = mine.filter { it.buy }
            val bestSell = sells.minOfOrNull { it.price }; val bestBuy = buys.maxOfOrNull { it.price }
            return HubQuote(
                hub, bestSell, bestBuy, sells.size, buys.size, sells.sumOf { it.volume }, buys.sumOf { it.volume },
                if (bestSell == null) 0 else sells.filter { it.price <= bestSell * (1 + NEAR) }.sumOf { it.volume },
                if (bestBuy == null) 0 else buys.filter { it.price >= bestBuy * (1 - NEAR) }.sumOf { it.volume },
                at,
            )
        }
    }
}

/** One day of a region's market history (ESI markets/{region}/history). */
data class HistoryDay(val date: String, val average: Double, val lowest: Double, val highest: Double, val volume: Long, val orders: Long)

/** The last month at a hub's region, in a few numbers: average daily units traded and the average price. */
data class HistorySummary(val days: List<HistoryDay>, val dailyVolume7: Double, val dailyVolume30: Double, val average30: Double?, val end: LocalDate? = null) {
    /** Units traded in the 30 days. */
    val units30: Long get() = days.sumOf { it.volume }

    companion object {
        /**
         * The 30 days that end yesterday (EVE time is UTC; ESI never has today, and publishes yesterday after downtime). ESI
         * leaves out days with no trades, so the averages divide by the calendar days, not by the rows: a hub where the
         * item sold twice in a month reads as thin, and one where it last traded months ago reads as empty.
         */
        fun of(rows: List<HistoryDay>, today: LocalDate = LocalDate.now(ZoneOffset.UTC)): HistorySummary {
            val end = today.minusDays(1)
            val dated = rows.mapNotNull { d -> runCatching { LocalDate.parse(d.date) }.getOrNull()?.let { it to d } }.sortedBy { it.first }
            fun window(n: Long) = dated.filter { it.first > end.minusDays(n) && it.first <= end }.map { it.second }
            val month = window(30); val week = window(7)
            val traded = month.sumOf { it.volume }
            val average = if (traded > 0) month.sumOf { it.average * it.volume } / traded else null
            return HistorySummary(month, week.sumOf { it.volume } / 7.0, traded / 30.0, average, end)
        }
    }
}

/**
 * The Market screen's data: the item catalog from the Worker, and live prices and history straight from public ESI,
 * the way the Sell plan reads buy orders (SellData). Orders are cached five minutes and history an hour, per region and
 * item, for the process; an incomplete book is never cached.
 */
object MarketPrices {
    const val ORDER_TTL = 5 * 60_000L
    const val HISTORY_TTL = 60 * 60_000L
    private const val MAX_PAGES = 20
    private const val PAGE_ROWS = 1000
    private val orders = ConcurrentHashMap<String, Pair<Long, List<MarketOrder>>>()
    private val history = ConcurrentHashMap<String, Pair<Long, List<HistoryDay>>>()
    private val catalogLock = Mutex()
    @Volatile private var catalog: MarketCatalog? = null

    private fun url(path: String, vararg query: Pair<String, String>) = EveNames.ESI.toHttpUrl().newBuilder().addPathSegments(path.trimEnd('/')).addPathSegment("").apply {
        query.forEach { (k, v) -> addQueryParameter(k, v) }
        addQueryParameter("compatibility_date", EveNames.COMPAT)
    }.build()

    /**
     * The catalog, read once per process: the stored copy revalidates with its ETag and is parsed off the main thread.
     * A failed refresh keeps the copy already in memory; offline, the copy stored on disk is used.
     */
    suspend fun catalog(c: AppContainer, refresh: Boolean = false): MarketCatalog = catalogLock.withLock {
        val held = catalog
        if (held != null && !refresh) return held
        val got = try { c.api.marketCatalogText() } catch (e: CancellationException) { throw e } catch (e: Exception) { if (held != null) return held else throw e }
        if (held != null && !got.changed) return held
        val parsed = withContext(Dispatchers.Default) { MarketCatalog.parse(got.value) } ?: throw IllegalStateException("The market catalog couldn’t be read.")
        catalog = parsed
        parsed
    }

    internal fun order(o: JsonObject): MarketOrder? = runCatching {
        MarketOrder(
            o["order_id"]!!.jsonPrimitive.longOrNull!!, o["is_buy_order"]?.jsonPrimitive?.booleanOrNull ?: false,
            o["price"]!!.jsonPrimitive.doubleOrNull!!, o["volume_remain"]!!.jsonPrimitive.longOrNull!!,
            o["location_id"]!!.jsonPrimitive.longOrNull!!, o["system_id"]?.jsonPrimitive?.longOrNull ?: 0,
        )
    }.getOrNull()

    internal fun day(o: JsonObject): HistoryDay? = runCatching {
        HistoryDay(
            o["date"]!!.jsonPrimitive.contentOrNull!!, o["average"]!!.jsonPrimitive.doubleOrNull!!,
            o["lowest"]?.jsonPrimitive?.doubleOrNull ?: 0.0, o["highest"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            o["volume"]!!.jsonPrimitive.longOrNull!!, o["order_count"]?.jsonPrimitive?.longOrNull ?: 0,
        )
    }.getOrNull()

    private suspend fun fetchArray(c: AppContainer, request: Request): Pair<JsonArray, Int?> = c.http.newCall(request).await().use { r ->
        if (!r.isSuccessful) throw IllegalStateException("ESI ${r.code}")
        (EchelonJson.parseToJsonElement(r.body.string()) as? JsonArray ?: JsonArray(emptyList())) to r.header("x-pages")?.toIntOrNull()
    }

    /** Every order (buy and sell) for [type] in [region], all pages. */
    suspend fun orders(c: AppContainer, region: Long, type: Long, now: () -> Long = System::currentTimeMillis): Pair<List<MarketOrder>, Long> {
        val key = "$region:$type"
        orders[key]?.takeIf { now() - it.first < ORDER_TTL }?.let { return it.second to it.first }
        val rows = ArrayList<MarketOrder>()
        var page = 1; var pages: Int? = null; var partial = false
        while (pages == null || page <= pages) {
            if (page > MAX_PAGES) { partial = true; break }
            val (list, xPages) = fetchArray(c, Request.Builder().url(url("markets/$region/orders", "type_id" to "$type", "order_type" to "all", "page" to "$page")).build())
            list.forEach { (it as? JsonObject)?.let(::order)?.let(rows::add) }
            pages = pages ?: xPages ?: if (list.size < PAGE_ROWS) page else Int.MAX_VALUE
            if (xPages == null && list.size < PAGE_ROWS) break
            page++
        }
        // The book can shift between page reads: an order that moved pages would count twice.
        val unique = rows.distinctBy { it.id }
        val at = now()
        if (!partial) orders[key] = at to unique
        return unique to at
    }

    /**
     * The item's quote at each hub, keyed by [MarketHub.key]; a hub whose read failed maps to a failed Result. Each
     * region's book is read once, however many hubs share it.
     */
    suspend fun quotes(c: AppContainer, type: Long, hubs: List<MarketHub> = MarketHub.ALL, now: () -> Long = System::currentTimeMillis): Map<String, Result<HubQuote>> = coroutineScope {
        hubs.groupBy { it.region }.map { (region, inRegion) ->
            async {
                val book = runCatching { orders(c, region, type, now) }.onFailure { if (it is CancellationException) throw it }
                inRegion.map { hub -> hub.key to book.map { (rows, at) -> HubQuote.of(hub, rows, at) } }
            }
        }.awaitAll().flatten().toMap()
    }

    /** The item's sell orders at each hub, cheapest first, for the shopping list's totals; read like [quotes]. */
    suspend fun books(c: AppContainer, type: Long, hubs: List<MarketHub> = MarketHub.ALL, now: () -> Long = System::currentTimeMillis): Map<String, Result<HubBook>> = coroutineScope {
        hubs.groupBy { it.region }.map { (region, inRegion) ->
            async {
                val book = runCatching { orders(c, region, type, now) }.onFailure { if (it is CancellationException) throw it }
                inRegion.map { hub -> hub.key to book.map { (rows, at) -> HubBook.of(hub, rows, at) } }
            }
        }.awaitAll().flatten().toMap()
    }

    /** The region's daily history for [type] (ESI keeps about a year), summarized over the last month. */
    suspend fun history(c: AppContainer, region: Long, type: Long, now: () -> Long = System::currentTimeMillis): HistorySummary {
        val key = "$region:$type"
        val rows = history[key]?.takeIf { now() - it.first < HISTORY_TTL }?.second ?: run {
            val (list, _) = fetchArray(c, Request.Builder().url(url("markets/$region/history", "type_id" to "$type")).build())
            list.mapNotNull { (it as? JsonObject)?.let(::day) }.also { history[key] = now() to it }
        }
        return HistorySummary.of(rows, Instant.ofEpochMilli(now()).atZone(ZoneOffset.UTC).toLocalDate())
    }

    /** Drops the cached orders for [type], so a refresh reads ESI again. */
    fun forget(type: Long) { orders.keys.removeIf { it.endsWith(":$type") } }
}
