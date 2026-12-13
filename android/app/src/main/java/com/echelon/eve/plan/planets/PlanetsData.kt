package com.echelon.eve.plan.planets

import com.echelon.eve.AppContainer
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.WingPilot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// The data behind Plan › Planets, as ui/screens/planets.js reads it: a pilot connected on this phone brings their own
// colonies (GET /api/session, operations.planets), the other pilot's come from GET /api/wing only at consent level 3.

/** Where one pilot's colonies came from. */
enum class PlanetsSource { Own, Wing, None }

/** One pilot's planet list before colonies.js: [planets] is null when there is nothing to list and [note] says why. */
data class PilotPlanets(val pilot: Pilot, val source: PlanetsSource, val planets: JsonArray?, val note: String?)

/** One pilot's colonies, attention first; [note] is set when the list is empty, in the web's words. */
data class PilotColonies(val pilot: Pilot, val source: PlanetsSource, val colonies: List<Colony>, val note: String?) {
    val pending: Boolean get() = colonies.any { it.pending }
}

/** The summary line: colonies, colonies with an expired extractor, colonies with one ending within 24 hours. */
data class PlanetsSummary(val colonies: Int, val expired: Int, val soon: Int)

data class PlanetsData(val pilots: List<PilotColonies>, val now: Long) {
    val all: List<Colony> get() = pilots.flatMap { it.colonies }
    val summary: PlanetsSummary get() = all.let { c -> PlanetsSummary(c.size, c.count { it.worst == ExtractorState.Expired }, c.count { it.worst == ExtractorState.Soon }) }
    /** The colony a deep link (Plan/planets/<id>) names, with its pilot. */
    fun find(planetId: Long): Pair<Pilot, Colony>? = pilots.firstNotNullOfOrNull { p -> p.colonies.firstOrNull { it.id == planetId }?.let { p.pilot to it } }
}

/** The Worker's {planets:[...], pending} (or a bare list), as its planet list. */
fun planetList(value: JsonElement?): JsonArray? = when (value) {
    is JsonArray -> value
    is JsonObject -> value["planets"] as? JsonArray
    else -> null
}

private const val WHAT = "planetary colonies"

/**
 * Which list each pilot shows, and why not when there is none (ui/screens/planets.js section()). The pilot connected on
 * this phone wins over what the wing shares, as on the web.
 */
fun pilotPlanets(state: PilotState, wing: WingPilot?): PilotPlanets {
    val name = state.name
    val private = state.private
    if (private != null) {
        val op = private.op("planets")
        val list = op?.value?.let(::planetList)
        val note = when {
            op?.permission == false -> "$name has not allowed Echelon to read $WHAT. Reconnect them in Settings to grant it."
            list != null && list.isNotEmpty() -> null
            op == null -> "Not synced yet."
            op.error != null && list == null -> "EVE did not answer for $WHAT: ${op.error}"
            op.permission == true || list != null -> "No colonies found."
            else -> "Not synced yet."
        }
        return PilotPlanets(state.pilot, PlanetsSource.Own, list?.takeIf { note == null }, note)
    }
    val shares = wing != null && wing.sharing && wing.shareLevel >= 3
    if (shares) {
        val list = planetList(wing!!.planets)
        val note = when {
            list != null && list.isNotEmpty() -> null
            wing.lastError != null && list == null -> "$name’s last sync failed: ${wing.lastError}"
            else -> "No colonies found."
        }
        return PilotPlanets(state.pilot, PlanetsSource.Wing, list?.takeIf { note == null }, note)
    }
    val how = when {
        wing == null || !wing.sharing -> null
        wing.shareLevel < 2 -> "$name shares skills, wallet and assets. To share ship, location, jobs, mining, fit, blueprints and planets too, $name reconnects once with both wing boxes ticked."
        else -> "$name shares ship, location, jobs and mining. To share the fit, blueprints and planets too, $name reconnects once and ticks the third box."
    }
    return PilotPlanets(state.pilot, PlanetsSource.None, null, listOfNotNull("$name’s colonies are not shared with the wing.", how).joinToString(" "))
}

/** The stored goods whose m³ the storage fill needs (each planet's vault). */
fun storedTypes(planets: List<PilotPlanets>): Set<Long> = planets.flatMap { p ->
    p.planets.orEmpty().flatMap { planet ->
        ((planet as? JsonObject)?.get("pins") as? JsonObject)?.get("vault").let { it as? JsonArray }.orEmpty()
            .mapNotNull { row -> (row as? JsonArray)?.firstOrNull()?.jsonPrimitive?.longOrNull }
    }
}.toSet()

/** The type ids to name: each colony's system and its extractors' products. */
fun namedIds(data: PlanetsData): Set<Long> = data.all.flatMap { c -> listOfNotNull(c.system) + c.ext.map { it.product } }.toSet()

/** colonies.js over each pilot's list. [volumes] gives m³ per unit for [storedTypes]; a type it lacks leaves fill unknown. */
suspend fun buildPlanets(planets: List<PilotPlanets>, bridge: PlannerBridge, now: Long, volumes: Map<Long, Double>): PlanetsData =
    PlanetsData(planets.map { p -> PilotColonies(p.pilot, p.source, p.planets?.let { bridge.colonies(it, now, volumes) }.orEmpty(), p.note) }, now)

/** Reads both pilots' colonies from what the app already synced, the stored goods' volumes and the names to show. */
class PlanetsLoader(private val c: AppContainer, private val clock: () -> Long = System::currentTimeMillis) {
    suspend fun load(): PlanetsData {
        val planets = Pilot.entries.map { pilotPlanets(c.pilots.state(it), c.wing.of(it)) }
        val volumes = c.eveNames.volumes(storedTypes(planets))
        val data = buildPlanets(planets, c.planners, clock(), volumes)
        c.eveNames.resolve(namedIds(data))
        return data
    }
}
