package com.echelon.eve.plan.planets

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Plan › Planets: the web's colonies.js (run in the planner bundle as planets.colonies) over the planets the Worker keeps,
// so expiry states, rates and storage fill match the website. ESI refreshes a colony only when it is viewed in game, so
// every figure is as of [Colony.updated].

/** Inside 24 hours an extractor is "soon" (colonies.js SOON). */
const val EXTRACTOR_SOON_MS = 24 * 3_600_000L

@Serializable
enum class ExtractorState {
    @SerialName("expired") Expired,
    @SerialName("soon") Soon,
    @SerialName("ok") Ok,
    @SerialName("unknown") Unknown,
}

/** One extractor: [end] is its expiry (epoch ms), null when ESI gave none; [perHour] is the current cycle's yield when the pins give it. */
@Serializable
data class Extractor(
    val product: Long,
    val heads: Int = 0,
    val end: Long? = null,
    val perHour: Double? = null,
    val state: ExtractorState = ExtractorState.Unknown,
)

/** The storage pins' combined hold in m³; [held] and [fill] (0..1) are null while a stored good's volume is unknown. */
@Serializable
data class ColonyStorage(val cap: Double, val held: Double? = null, val fill: Double? = null)

/**
 * One colony as colonies.js colony() returns it. [worst] is the most urgent extractor state (null without extractors);
 * [pending] means the Worker has not read its pins yet ("Details still loading" on the web).
 */
@Serializable
data class Colony(
    val id: Long,
    val type: String = "",
    val name: String = "",
    val system: Long? = null,
    val level: Int? = null,
    val pinCount: Int? = null,
    val ext: List<Extractor> = emptyList(),
    val worst: ExtractorState? = null,
    val factories: Int = 0,
    val perHour: Double = 0.0,
    val hasRates: Boolean = false,
    val storage: ColonyStorage? = null,
    val links: Int? = null,
    val updated: Long? = null,
    val pending: Boolean = false,
)

private val json = Json { ignoreUnknownKeys = true }

/**
 * [planets] is the Worker's list (operations.planets.value.planets, or a wingmate's planets.planets); [volumes] maps a
 * stored type id to m³ per unit. The answer is sorted like the web: expired first, then expiring, then by planet type.
 */
suspend fun PlannerBridge.colonies(planets: JsonArray, now: Long, volumes: Map<Long, Double> = emptyMap()): List<Colony> {
    val args = buildJsonObject {
        put("planets", planets)
        put("now", now)
        put("volumes", buildJsonObject { volumes.forEach { (id, m3) -> put(id.toString(), JsonPrimitive(m3)) } })
    }
    return json.decodeFromString(callRaw("planets.colonies", args.toString()))
}
