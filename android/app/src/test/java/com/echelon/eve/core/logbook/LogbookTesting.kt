package com.echelon.eve.core.logbook

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.File

/** One QuickJS engine with the app's bundle for every Logbook test (loading it takes a moment). */
internal object TestBridge {
    val calls: JournalCalls by lazy { JournalCalls(PlannerBridge(File("src/main/assets/planners.js").readText())) }
}

internal const val NOW = 1_795_000_000_000L
internal val FIO = Pilot.Fiofka.id
internal val DEC = Pilot.Decxus.id
internal const val T_FIO = "token-fiofka"
internal const val T_DEC = "token-decxus"

/** A clock that moves one second per reading, and ids that count up, so every run gives the same journal. */
internal class Ticks(private var at: Long = NOW) { fun now() = at.also { at += 1000 } }
internal class Ids(private val prefix: String = "id") { private var n = 0; fun next() = "$prefix-${++n}" }

internal fun fields(title: String, pilot: String = "Fiofka", date: String = "2026-12-01", category: String = "Adventure") =
    EntryFields(title = title, body = "Notes for $title.", date = date, pilot = pilot, category = category)

internal fun entryJson(id: String, title: String, pilot: String = "Fiofka", updatedAt: Long = NOW - 1000, extra: Map<String, JsonElement> = emptyMap()) =
    JsonObject(mapOf("id" to JsonPrimitive(id), "title" to JsonPrimitive(title), "pilot" to JsonPrimitive(pilot), "date" to JsonPrimitive("2026-12-01"),
        "body" to JsonPrimitive("Notes for $title."), "category" to JsonPrimitive("Adventure"), "updatedAt" to JsonPrimitive(updatedAt)) + extra)

/**
 * The Worker's journal (worker/index.js journal()), in memory: records owned by a pilot (entries) or the wing (0), a
 * global rev, pages of [page], a change applied only at the rev it was based on, another pilot's record denied.
 */
internal class FakeJournal(private val page: Int = 500) : JournalApi {
    data class Row(val kind: String, val id: String, val owner: Long, val rev: Long, val record: JsonObject?)
    val rows = linkedMapOf<String, Row>()
    val log = mutableListOf<String>()
    /** Every change body that reached the server. */
    val sent = mutableListOf<JsonObject>()
    var rev = 0L
    var beforePull: suspend () -> Unit = {}

    private fun who(token: String) = when (token) { T_FIO -> FIO; T_DEC -> DEC; else -> error("unknown token") }

    /** A record written by another device (the website), as that pilot. */
    fun write(owner: Long, record: JsonObject?, id: String = record!!.getValue("id").jsonPrimitive.content, kind: String = "entry") {
        rows["$kind:$id"] = Row(kind, id, owner, ++rev, record)
    }

    fun record(id: String) = rows["entry:$id"]?.record

    private fun out(r: Row) = buildJsonObject { put("kind", r.kind); put("id", r.id); put("rev", r.rev); put("updatedAt", 0); put("record", r.record ?: JsonNull) }

    override suspend fun pull(token: String, since: Long): JsonObject {
        beforePull()
        val me = who(token)
        log += "pull ${if (me == FIO) "Fiofka" else "Decxus"} since $since"
        val top = rev
        val found = rows.values.filter { it.rev > since && it.rev <= top && (it.owner == 0L || it.owner == me) }.sortedBy { it.rev }
        val more = found.size > page
        val shown = found.take(page)
        return buildJsonObject {
            put("rev", if (more) shown.last().rev else maxOf(since, top)); put("more", more)
            put("records", buildJsonArray { shown.forEach { add(out(it)) } })
        }
    }

    override suspend fun push(token: String, changes: JsonArray): JsonObject {
        val me = who(token)
        log += "push ${if (me == FIO) "Fiofka" else "Decxus"} ${changes.size}"
        require(changes.size in 1..40) { "Send between 1 and 40 journal changes." }
        val applied = mutableListOf<JsonElement>(); val denied = mutableListOf<JsonElement>(); val conflicts = mutableListOf<JsonElement>()
        for (c in changes) {
            val o = c.jsonObject
            sent += o
            val kind = o.getValue("kind").jsonPrimitive.content; val id = o.getValue("id").jsonPrimitive.content
            val base = o.getValue("base").jsonPrimitive.long; val record = o["record"] as? JsonObject
            val owner = if (kind == "goal") 0L else me
            val row = rows["$kind:$id"]
            when {
                row != null && row.owner != owner -> denied += buildJsonObject { put("kind", kind); put("id", id) }
                row != null && row.rev != base -> conflicts += out(row)
                row == null && record == null -> applied += buildJsonObject { put("kind", kind); put("id", id); put("rev", 0) }
                else -> { rows["$kind:$id"] = Row(kind, id, owner, ++rev, record); applied += buildJsonObject { put("kind", kind); put("id", id); put("rev", rev) } }
            }
        }
        return buildJsonObject { put("applied", JsonArray(applied)); put("denied", JsonArray(denied)); put("conflicts", JsonArray(conflicts)) }
    }
}

internal fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
