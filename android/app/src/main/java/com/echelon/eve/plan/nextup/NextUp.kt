package com.echelon.eve.plan.nextup

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Next up: the website Bridge's list of what to do now (nextup.js), run in the planner bundle as nextup.steps. The rows,
// their order and their words come from the website; the app only draws them and opens [NextUpOpen].

/** The app screen a row opens: [destination] is a [com.echelon.eve.nav.Destination] name, [key] a sub-screen on it, [arg] as a SubRoute takes it. */
@Serializable
data class NextUpOpen(val destination: String, val key: String, val arg: String? = null)

/** One row as nextup.js builds it; [kind] is alert, passive, active, training or together; [figure] with [note] is its number. */
@Serializable
data class NextUpStep(
    val kind: String,
    val act: String? = null,
    val label: String,
    val title: String,
    val why: String,
    val figure: String? = null,
    val note: String? = null,
    val button: String,
    val open: NextUpOpen? = null,
)

/** [pricing] is false while the market picks are not in yet: those rows are missing, not empty. */
@Serializable
data class NextUp(val steps: List<NextUpStep> = emptyList(), val pricing: Boolean = false)

/** One connected pilot as nextup.steps reads it: [queue] and [jobs] are the ESI arrays the Worker keeps. */
data class NextUpPilot(val key: String, val name: String, val queue: JsonArray? = null, val jobs: JsonArray? = null)

private val json = Json { ignoreUnknownKeys = true }

/**
 * [me] is the flying pilot's key; every pilot's jobs count, as on the Bridge. [haulStops] are the saved Haul plan's stop
 * names, [goals] the journal's goal records, [names] type id → name. [opportunities] and [caps] are the market picks and
 * the wing's readiness when the app has them (JSON as bridge.js and capabilities.js give them).
 */
suspend fun PlannerBridge.nextUp(
    me: String,
    pilots: List<NextUpPilot>,
    now: Long,
    haulStops: List<String> = emptyList(),
    goals: JsonArray = JsonArray(emptyList()),
    names: Map<Long, String> = emptyMap(),
    opportunities: JsonObject? = null,
    caps: JsonArray? = null,
): NextUp {
    val args = buildJsonObject {
        put("me", me)
        put("pilots", buildJsonArray {
            pilots.forEach { p -> add(buildJsonObject {
                put("key", p.key)
                put("name", p.name)
                p.queue?.let { put("queue", it) }
                p.jobs?.let { put("jobs", it) }
            }) }
        })
        put("haulStops", buildJsonArray { haulStops.forEach { add(JsonPrimitive(it)) } })
        put("goals", goals)
        put("names", buildJsonObject { names.forEach { (id, n) -> put(id.toString(), n) } })
        opportunities?.let { put("opportunities", it) }
        caps?.let { put("caps", it) }
        put("now", now)
    }
    return json.decodeFromString(callRaw("nextup.steps", args.toString()))
}
