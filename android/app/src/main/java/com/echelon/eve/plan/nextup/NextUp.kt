package com.echelon.eve.plan.nextup

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.nextup.NextUp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The bridge call behind Next up (models and the shared board: core.nextup). The rows, their order and their words come
// from the website's nextup.js; NextUpLoader gathers the inputs.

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
