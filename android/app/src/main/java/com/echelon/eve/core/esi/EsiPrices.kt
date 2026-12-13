package com.echelon.eve.core.esi

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.api.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.WeakHashMap

/**
 * ESI's public prices (markets/prices/), as the website's loadPrices reads them: [prices] is the average price, else the
 * adjusted one (what assets are valued at), [adjusted] the adjusted price alone (what industry costs use). Read at most
 * once an hour; a failure keeps what was there and the next call tries again.
 */
class EsiPrices(private val http: OkHttpClient, private val base: HttpUrl = EveNames.ESI.toHttpUrl(), private val clock: () -> Long = System::currentTimeMillis) {
    private val _prices = MutableStateFlow<Map<Long, Double>>(emptyMap())
    /** Type id to average price, else adjusted price, else 0 (the web's `average_price || adjusted_price || 0`). */
    val prices: StateFlow<Map<Long, Double>> = _prices.asStateFlow()
    private val _adjusted = MutableStateFlow<Map<Long, Double>>(emptyMap())
    /** Type id to adjusted price, else 0. */
    val adjusted: StateFlow<Map<Long, Double>> = _adjusted.asStateFlow()
    private var at: Long? = null
    private val mutex = Mutex()

    /** Reads the list when it is over an hour old, was never read or [force] is set; returns [prices]. */
    suspend fun refresh(force: Boolean = false): Map<Long, Double> = mutex.withLock {
        // `at` rather than a non-empty list: an empty answer is still an answer, not a reason to ask again on every call.
        if (!force && at?.let { clock() - it < HOUR } == true) return@withLock _prices.value
        val url = base.newBuilder().addPathSegments("markets/prices").addPathSegment("").addQueryParameter("compatibility_date", EveNames.COMPAT).build()
        val text = runCatching { http.newCall(Request.Builder().url(url).build()).await().use { r -> if (r.isSuccessful) r.body.string() else null } }.getOrNull()
        val rows = text?.let { t -> runCatching { EchelonJson.parseToJsonElement(t) as JsonArray }.getOrNull() } ?: return@withLock _prices.value
        // About 15k rows: built off the caller's thread, which may be the main one.
        val (avg, adjOnly) = withContext(Dispatchers.Default) {
            val avg = HashMap<Long, Double>(rows.size)
            val adjOnly = HashMap<Long, Double>(rows.size)
            for (row in rows) {
                val o = row as? JsonObject ?: continue
                val id = (o["type_id"] as? JsonPrimitive)?.longOrNull ?: continue
                val adj = (o["adjusted_price"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it != 0.0 } ?: 0.0
                avg[id] = (o["average_price"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it != 0.0 } ?: adj
                adjOnly[id] = adj
            }
            avg to adjOnly
        }
        _prices.value = avg
        _adjusted.value = adjOnly
        at = clock()
        avg
    }

    companion object { const val HOUR = 3_600_000L }
}

private val sharedPrices = WeakHashMap<AppContainer, EsiPrices>()
/** One price list per app, shared by every feature that values items (fetched once an hour for all of them). */
val AppContainer.esiPrices: EsiPrices get() = synchronized(sharedPrices) { sharedPrices.getOrPut(this) { EsiPrices(http) } }
