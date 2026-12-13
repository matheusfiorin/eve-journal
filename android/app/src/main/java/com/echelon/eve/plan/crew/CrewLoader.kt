package com.echelon.eve.plan.crew

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.esi.esiPrices
import com.echelon.eve.core.esi.skillGroups
import com.echelon.eve.core.model.AssetSummary
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.Ship
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.core.model.Skills
import com.echelon.eve.core.model.WingPilot
import com.echelon.eve.plan.PlanJson
import com.echelon.eve.plan.goals.goals
import com.echelon.eve.plan.locationOf
import com.echelon.eve.plan.plan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.WeakHashMap

// The Crew screen's data, as the website's crewInput (ui/screens/bridge.js) and summary(p) (ui/state.js) gather it: a
// pilot connected on this phone brings their own private snapshot; the other comes from GET /api/wing (wallet, assets
// and ship only when they share) else the public skill sheet. Holdings are valued at ESI's average prices.

/**
 * One pilot as this phone knows them, before crew.plan. [shares] is false for a wingmate who doesn't share with the wing
 * (crew.js then counts their skills and queue only); [assets] null means not shared or not read.
 */
internal data class CrewSource(
    val pilot: Pilot,
    val shares: Boolean,
    val skills: Skills?,
    val queue: List<SkillQueueItem>,
    val wallet: Double?,
    val assets: AssetSummary?,
    val ship: Long?,
    val location: Long?,
)

/** What crew.plan should know of [state]'s pilot: their own snapshot wins over the wing's; null when nothing is known. */
internal fun crewSource(state: PilotState, wing: WingPilot?): CrewSource? {
    val own = state.private
    if (own != null) {
        fun <T> op(key: String, read: (JsonElement) -> T?): T? = own.op(key)?.value?.let { runCatching { read(it) }.getOrNull() }
        return CrewSource(
            state.pilot, shares = true, skills = own.skills ?: wing?.skills ?: state.public?.skills, queue = own.queue.ifEmpty { state.public?.queue.orEmpty() },
            wallet = op("wallet") { (it as? JsonPrimitive)?.doubleOrNull?.takeIf { v -> v.isFinite() } },
            assets = op("assets") { EchelonJson.decodeFromJsonElement(AssetSummary.serializer(), it) },
            ship = op("ship") { EchelonJson.decodeFromJsonElement(Ship.serializer(), it).shipTypeId },
            location = locationOf(state, wing)?.solarSystemId,
        )
    }
    if (wing == null && state.public == null) return null
    val shares = wing?.sharing == true
    return CrewSource(
        state.pilot, shares = shares, skills = wing?.skills ?: state.public?.skills, queue = state.public?.queue.orEmpty(),
        wallet = wing?.wallet?.takeIf { shares && it.isFinite() }, assets = wing?.assets?.takeIf { shares },
        ship = wing?.ship?.shipTypeId?.takeIf { shares }, location = wing?.location?.solarSystemId?.takeIf { shares },
    )
}

/** One asset type valued (model.js assetHoldings): quantity × the price, 0 when ESI has none. */
internal data class Holding(val type: Long, val quantity: Long, val value: Double)

/** The summary's types valued at [prices], most valuable first. */
internal fun holdingsOf(summary: AssetSummary, prices: Map<Long, Double>): List<Holding> =
    summary.types.mapNotNull { row ->
        val type = row.getOrNull(0) ?: return@mapNotNull null
        val qty = row.getOrNull(1) ?: return@mapNotNull null
        Holding(type, qty, qty * (prices[type] ?: 0.0))
    }.sortedByDescending { it.value }

/** How many of each pilot's most valuable types get a name and a category (the spec's top 60). */
internal const val NAMED_TYPES = 60

/**
 * ESI's industry/systems rows as crew.plan's costIndices: system id → {activity: index} (ui/marketdata.js). Rows that
 * don't read are skipped.
 */
internal fun costIndexRows(rows: JsonArray): Map<Long, JsonObject> = rows.mapNotNull { row ->
    val o = row as? JsonObject ?: return@mapNotNull null
    val id = (o["solar_system_id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
    val list = o["cost_indices"] as? JsonArray ?: return@mapNotNull null
    id to buildJsonObject {
        for (c in list) {
            val e = c as? JsonObject ?: continue
            val activity = (e["activity"] as? JsonPrimitive)?.contentOrNull ?: continue
            (e["cost_index"] as? JsonPrimitive)?.doubleOrNull?.let { put(activity, it) }
        }
    }
}.toMap()

/**
 * Everything crew.plan takes besides the pilots, already looked up. [groups] are the skill groups as SkillGroups.json()
 * gives them (`[{name, types}]`, what pilot.title takes too); empty until they are known, and then no titles or roles.
 */
internal data class CrewLookups(
    val names: Map<Long, String> = emptyMap(),
    val categories: Map<Long, String> = emptyMap(),
    val groups: JsonArray = JsonArray(emptyList()),
    val adjusted: Map<Long, Double> = emptyMap(),
    val costIndices: Map<Long, JsonObject> = emptyMap(),
    val goals: List<JsonObject> = emptyList(),
)

private fun <V> idMap(map: Map<Long, V>, value: (V) -> JsonElement): JsonObject = JsonObject(map.entries.associate { (k, v) -> k.toString() to value(v) })

/** crew.plan's input (crew.js): [me] flies, then the pilots in [sources] with their holdings at [prices]. */
internal fun crewArgs(me: Pilot?, sources: List<CrewSource>, prices: Map<Long, Double>, look: CrewLookups): JsonObject = buildJsonObject {
    me?.let { put("me", it.displayName) }
    put("pilots", buildJsonArray {
        for (s in sources) add(buildJsonObject {
            put("name", s.pilot.displayName)
            put("id", s.pilot.id)
            put("sharing", s.shares)
            s.skills?.let { put("skills", PlanJson.encodeToJsonElement(Skills.serializer(), it)) }
            put("queue", PlanJson.encodeToJsonElement(ListSerializer(SkillQueueItem.serializer()), s.queue))
            s.wallet?.let { put("wallet", it) }
            s.ship?.let { put("ship", it) }
            s.location?.let { put("location", it) }
            s.assets?.let { a ->
                put("holdings", buildJsonArray {
                    holdingsOf(a, prices).forEach { h -> add(buildJsonObject { put("type", h.type); put("quantity", h.quantity); put("value", h.value) }) }
                })
            }
        })
    })
    put("names", idMap(look.names) { JsonPrimitive(it) })
    put("categories", idMap(look.categories) { JsonPrimitive(it) })
    put("groups", look.groups)
    // Skill names only feed the milestones (skills trained to V); the names map already holds them.
    put("skillNames", idMap(look.names.filterKeys { id -> sources.any { s -> s.skills?.skills.orEmpty().any { it.skillId == id } } }) { JsonPrimitive(it) })
    put("adjusted", idMap(look.adjusted) { JsonPrimitive(it) })
    put("costIndices", idMap(look.costIndices) { it })
    put("goals", JsonArray(look.goals))
}

/**
 * The screen's data: the plan, and whether ESI's prices were missing (every holding then reads 0 ISK). [nextUp] is
 * crew.plan's `nextUp` as it came ({opportunities, caps}), what Next up's market and training rows are built from.
 */
data class CrewData(val plan: CrewPlan, val pricesMissing: Boolean, val nextUp: JsonObject? = null)

/**
 * Gathers both pilots and what ESI knows of their things, then runs crew.plan. With the market loaded (PlanEngine)
 * the flying pilot's live picks are priced; without it the wing is scored on skills, ships, materials and wallets.
 */
class CrewLoader(private val c: AppContainer) {
    /** Off the main thread: the price list (~15k rows), the asset decodes and the plan's answer are all parsed here. */
    suspend fun load(me: Pilot?): CrewData = withContext(Dispatchers.Default) { gather(me) }

    private suspend fun gather(me: Pilot?): CrewData {
        val sources = Pilot.entries.mapNotNull { p -> crewSource(c.pilots.state(p), c.wing.of(p)) }
            // The flying pilot first, as crew.js orders them (it sorts by `me` too).
            .sortedByDescending { it.pilot == me }
        val prices = runCatching { c.esiPrices.refresh() }.getOrDefault(c.esiPrices.prices.value)
        val top = sources.flatMap { s -> s.assets?.let { holdingsOf(it, prices) }.orEmpty().take(NAMED_TYPES).map { it.type } }.distinct()
        val ships = sources.mapNotNull { it.ship }
        val fives = sources.flatMap { s -> s.skills?.skills.orEmpty().filter { it.trainedLevel == 5 }.map { it.skillId } }
        val named = (top + ships + fives).toSet()
        // A failed lookup leaves the type uncategorised ("Other") or the title unranked; the plan still runs. So do
        // missing prices (every holding at 0 ISK), goals and cost indices (no live picks, as on the site).
        val categories = runCatching { c.eveNames.categories(top + ships) }.getOrDefault(emptyMap())
        val groups = runCatching { c.skillGroups.json() }.getOrNull() ?: JsonArray(emptyList())
        runCatching { c.eveNames.resolve(named) }
        val names = c.eveNames.names.value.filterKeys { it in named }
        // The live picks need the map, meta and order book in the engine; without them crew.plan scores without picks.
        val engine = runCatching { c.plan.ready() }.getOrNull()
        val bridge = engine ?: c.planners
        val goals = runCatching { c.goals.goals.value }.getOrNull().orEmpty().map { it.record }
        val look = CrewLookups(names, categories, groups, goals = goals,
            adjusted = if (engine != null) c.esiPrices.adjusted.value else emptyMap(),
            costIndices = if (engine != null) runCatching { costIndices(sources.firstOrNull()?.location) }.getOrDefault(emptyMap()) else emptyMap())
        val args = withContext(Dispatchers.Default) { crewArgs(me, sources, prices, look) }
        val answer = bridge.call("crew.plan", args)
        return CrewData(crewPlan(answer), pricesMissing = prices.isEmpty(), nextUp = (answer as? JsonObject)?.get("nextUp") as? JsonObject)
    }

    /** The industry cost indices of the flying pilot's system and Jita (the live pick falls back to Jita), read hourly. */
    private suspend fun costIndices(here: Long?): Map<Long, JsonObject> {
        val all = Indices.of(c).rows(c)
        return listOfNotNull(here, JITA).mapNotNull { id -> all[id]?.let { id to it } }.toMap()
    }

    private class Indices {
        private val mutex = Mutex()
        private var at = 0L
        private var rows: Map<Long, JsonObject> = emptyMap()

        /** industry/systems once an hour; a failure keeps the last rows and asks again next time. */
        suspend fun rows(c: AppContainer): Map<Long, JsonObject> = mutex.withLock {
            if (System.currentTimeMillis() - at < HOUR) return@withLock rows
            val got = withContext(Dispatchers.IO) { c.eveNames.getArray("industry/systems/")?.let(::costIndexRows) }
            if (got != null) { rows = got; at = System.currentTimeMillis() }
            rows
        }

        companion object {
            private val all = WeakHashMap<AppContainer, Indices>()
            fun of(c: AppContainer): Indices = synchronized(all) { all.getOrPut(c) { Indices() } }
        }
    }
}

private const val JITA = 30000142L
private const val HOUR = 3_600_000L
