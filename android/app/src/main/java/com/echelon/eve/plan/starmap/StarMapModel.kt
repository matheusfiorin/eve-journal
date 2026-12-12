package com.echelon.eve.plan.starmap

import com.echelon.eve.core.model.SolarSystem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

// The Star map's data as the bridge gives it (android/js/plan/map.js): the web's region layout and system panel. The
// screen only draws; every position and fact comes from the web's own modules, so the app and the site agree.

/** A system on the region map, in layout units (map.js regionLayout: 28 units per grid cell). */
data class MapNode(val id: Long, val x: Float, val y: Float)

/** A gate inside the region; [cross] when it links two constellations (drawn dashed, as on the site). */
data class MapEdge(val a: Long, val b: Long, val cross: Boolean)

/** A gate out of the region: a stub from [from] toward [to] in [region]; several stubs to one system share a [label]. */
data class MapExit(val from: Long, val to: Long, val x: Float, val y: Float, val label: Boolean, val region: Long)

/** One region's schematic map (map.region). */
data class RegionMap(val region: Long, val name: String, val width: Float, val height: Float, val nodes: List<MapNode>, val edges: List<MapEdge>, val exits: List<MapExit>) {
    val byId: Map<Long, MapNode> = nodes.associateBy { it.id }

    companion object {
        fun parse(e: JsonElement): RegionMap {
            val o = e.jsonObject
            fun n(x: JsonElement) = x.jsonPrimitive.float
            return RegionMap(
                o.getValue("region").jsonPrimitive.long, o["name"]?.jsonPrimitive?.content.orEmpty(), n(o.getValue("width")), n(o.getValue("height")),
                o.getValue("nodes").jsonArray.map { val a = it.jsonArray; MapNode(a[0].jsonPrimitive.long, n(a[1]), n(a[2])) },
                o.getValue("edges").jsonArray.map { val a = it.jsonArray; MapEdge(a[0].jsonPrimitive.long, a[1].jsonPrimitive.long, a[2].jsonPrimitive.boolean) },
                o.getValue("exits").jsonArray.map {
                    val x = it.jsonObject
                    MapExit(x.getValue("from").jsonPrimitive.long, x.getValue("to").jsonPrimitive.long, n(x.getValue("x")), n(x.getValue("y")),
                        x["label"]?.jsonPrimitive?.boolean ?: true, x.getValue("region").jsonPrimitive.long)
                },
            )
        }
    }
}

@Serializable data class PanelSystem(val id: Long, val name: String, val sec: Double, val region: Long)
@Serializable data class PanelStation(val id: Long, val name: String, val services: List<String> = emptyList())
@Serializable data class PanelRoute(val jumps: Int, val risky: Int = 0, val ids: List<Long> = emptyList())
@Serializable data class PanelFw(val occupier: Long? = null, val contested: String = "", val share: Double = 0.0)
@Serializable data class PanelIncursion(val state: String = "", val influence: Double = 0.0)
@Serializable data class PanelIndustry(val manufacturing: Double? = null, val me: Double = 0.0)

/** The system's live facts: the last hour's kills and jumps (ESI), ~24 h kills (the market's history), who holds it, incursion, cost index. */
@Serializable
data class PanelLive(
    val shipKills: Int = 0, val podKills: Int = 0, val npcKills: Int = 0, val jumps: Int = 0, val kills24: Double? = null,
    val sov: Long? = null, val fw: PanelFw? = null, val incursion: PanelIncursion? = null, val industry: PanelIndustry? = null,
)

/** The system sheet's facts (map.panel): where it is, its gates and NPC stations, and the safe route from the pilot. */
@Serializable
data class SystemPanel(
    val id: Long = 0, val name: String = "", val sec: Double = 0.0, val region: Long = 0, val regionName: String = "", val constellation: String = "",
    val belts: Int = 0, val gates: List<PanelSystem> = emptyList(), val stations: List<PanelStation> = emptyList(), val route: PanelRoute? = null, val live: PanelLive? = null,
    val error: String? = null,
)

/** A search hit: a system (opens its region and selects it) or a whole region. */
data class MapHit(val id: Long, val name: String, val region: Long, val regionName: String, val sec: Double?) {
    val isRegion get() = sec == null
}

/** Where the map opens: the screen's arg uses the site's query (r=region&s=system), so a site link opens the same place. */
data class MapPlace(val region: Long? = null, val selected: Long? = null) {
    companion object {
        fun parse(arg: String?): MapPlace {
            if (arg.isNullOrBlank()) return MapPlace()
            val q = arg.substringAfter('?').removePrefix("#")
            val params = q.split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            fun id(k: String) = params[k]?.toLongOrNull()?.takeIf { it > 0 }
            // A bare number is a system id, the most common link ("open Jita on the map").
            val bare = q.toLongOrNull()?.takeIf { it > 0 && '=' !in q }
            return MapPlace(id("r"), id("s") ?: bare)
        }
    }
    fun query(): String = listOfNotNull(region?.let { "r=$it" }, selected?.let { "s=$it" }).joinToString("&")
}

object MapSearch {
    /**
     * Systems and regions whose name matches [query]: names that start with it first, then names that contain it, each
     * alphabetical; regions after systems with the same rank. Wormhole systems (no region map) are left out.
     */
    fun find(query: String, systems: Collection<SolarSystem>, regions: Map<Long, String>, limit: Int = 6): List<MapHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val hits = systems.filter { it.region < 11_000_000 }.map { MapHit(it.id, it.name, it.region, regions[it.region].orEmpty(), it.sec) } +
            regions.filterKeys { it < 11_000_000 }.map { (id, name) -> MapHit(id, name, id, name, null) }
        fun rank(h: MapHit) = when { h.name.equals(q, ignoreCase = true) -> 0; h.name.startsWith(q, ignoreCase = true) -> 1; h.name.contains(q, ignoreCase = true) -> 2; else -> 3 }
        return hits.map { it to rank(it) }.filter { it.second < 3 }
            .sortedWith(compareBy({ it.second }, { if (it.first.isRegion) 1 else 0 }, { it.first.name.lowercase() })).take(limit).map { it.first }
    }

    /** The gate map's region names (universe.regions). */
    fun regions(gateMap: JsonObject?): Map<Long, String> =
        (gateMap?.get("regions") as? JsonObject)?.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v.jsonPrimitive.content } }?.toMap().orEmpty()
}
