package com.echelon.eve.core.map

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The Star map's live data, loaded into the planner bridge (android/js/plan/map.js) as the website's mapLive() loads it:
 * five public ESI feeds read together and kept 10 minutes, or 1 minute when one failed so it is retried soon. A failed
 * feed is named in [Status.failed], so the map can say so instead of showing an empty overlay. Industry cost indices
 * (the Manufacturing index overlay and the system panel) are read at most once an hour, and the map works without them.
 *
 * [fetch] reads one ESI path (for example "universe/system_kills") and gives its body, or null when the call failed.
 */
class MapLive(private val bridge: PlannerBridge, private val fetch: suspend (path: String) -> String?, private val now: () -> Long = System::currentTimeMillis) {
    /** What the map's status line shows: when the feeds were read, which failed, and the totals over New Eden. */
    data class Status(val at: Long, val failed: List<String>, val shipKills: Int, val jumps: Int, val incursions: Int)

    private val mutex = Mutex()
    private var status: Status? = null
    private var indicesAt: Long? = null

    /** Loads the feeds into the bridge when they are stale (or were never loaded) and returns their status. */
    suspend fun ensure(): Status = mutex.withLock {
        val t = now()
        if (indicesAt.let { it == null || t - it >= INDICES_MS }) {
            fetch(INDICES)?.takeIf(::isList)?.let { rows -> bridge.callRaw("map.costIndices", "{\"rows\":$rows}"); indicesAt = t }
        }
        status?.takeIf { t - it.at < if (it.failed.isEmpty()) FRESH_MS else RETRY_MS }?.let { return@withLock it }
        val answers = coroutineScope { FEEDS.map { (key, path) -> async { key to fetch(path)?.takeIf(::isList) } }.awaitAll() }
        val failed = answers.filter { it.second == null }.map { it.first }
        val args = buildString {
            append("{\"at\":").append(t)
            answers.forEach { (key, body) -> append(",\"").append(key).append("\":").append(body ?: "[]") }
            append(",\"failed\":[").append(failed.joinToString(",") { "\"$it\"" }).append("]}")
        }
        val out = Json.parseToJsonElement(bridge.callRaw("map.live", args)).jsonObject
        Status(out.getValue("at").jsonPrimitive.long, out.getValue("failed").jsonArray.map { it.jsonPrimitive.content },
            out.getValue("shipKills").jsonPrimitive.int, out.getValue("jumps").jsonPrimitive.int, out.getValue("incursions").jsonPrimitive.int).also { status = it }
    }

    companion object {
        /** The feed keys the website uses (map.js liveFrom, and the names in `failed`) and their ESI paths. */
        val FEEDS = listOf("kills" to "universe/system_kills", "jumps" to "universe/system_jumps", "sov" to "sovereignty/map", "fw" to "fw/systems", "incursions" to "incursions")
        const val INDICES = "industry/systems"
        const val FRESH_MS = 600_000L
        const val RETRY_MS = 60_000L
        const val INDICES_MS = 3_600_000L
    }
}

// ESI answers these with a JSON list; anything else (an error page, an object) counts as failed.
private fun isList(body: String) = body.trimStart().startsWith("[")
