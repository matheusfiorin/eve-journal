package com.echelon.eve.core.logbook

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.long
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The website's journal rules and sync protocol (android/js/journal.js: model.js and ui/syncplan.js) as typed calls on
 * the planner bridge. Entries and the sync bookkeeping stay JSON end to end, so a field a newer website build added to
 * an entry survives a round trip through the phone.
 *
 * A meta here is the syncplan meta, `{cursor:{pilotId:rev}, known:{"entry:<id>":{rev, owner, fp}}}`; the on/off switch
 * is kept beside it by [LogbookStore].
 */
class JournalCalls(private val bridge: PlannerBridge) {
    /** An answer that is either the value or the website's error message. */
    sealed interface Checked<out T> {
        data class Ok<T>(val value: T) : Checked<T>
        data class Refused(val message: String) : Checked<Nothing>
    }

    data class Remote(val entries: JsonArray, val meta: JsonObject, val copies: Int)
    data class Summary(val added: Int, val newer: Int, val kept: Int)

    private fun error(o: JsonElement): String? = ((o as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull

    /** The record as the website would store it (key order, extra fields kept), or why it isn't a valid entry. */
    suspend fun validateEntry(entry: JsonObject): Checked<JsonObject> {
        val out = bridge.call("journal.validateEntry", buildJsonObject { put("entry", entry) })
        return error(out)?.let { Checked.Refused(it) } ?: Checked.Ok((out as JsonObject).getValue("entry") as JsonObject)
    }

    /** The entries of a saved journal, checked like a backup file, or why the website would refuse them. */
    suspend fun validate(entries: JsonArray): Checked<JsonArray> {
        val out = bridge.call("journal.validate", buildJsonObject { put("entries", entries) })
        return error(out)?.let { Checked.Refused(it) } ?: Checked.Ok((out as JsonObject).getValue("entries") as JsonArray)
    }

    /** model.js editedAt: now, or one past the record's last stamp [prior] when the clock is behind it. */
    suspend fun editedAt(prior: Long?, now: Long): Long =
        bridge.call("journal.editedAt", buildJsonObject {
            if (prior == null) put("prior", JsonNull) else put("prior", buildJsonObject { put("updatedAt", prior) })
            put("now", now)
        }).jsonPrimitive.long

    /** The entries that match, newest first (model.js filterEntries). Empty strings match everything. */
    suspend fun filter(entries: JsonArray, query: String = "", pilot: String = "", category: String = ""): JsonArray =
        bridge.call("journal.filter", buildJsonObject { put("entries", entries); put("query", query); put("pilot", pilot); put("category", category) }) as JsonArray

    /**
     * What [pilotId]'s session should send. [owners] maps a pilot's name to their id for the pilots connected here, and
     * [flying] is the pilot an entry goes to when the pilot named on it isn't connected (journalsync.js ownerOf).
     */
    suspend fun changes(entries: JsonArray, meta: JsonObject, pilotId: Long, owners: Map<String, Long>, flying: Long?): JsonArray =
        bridge.call("journal.changes", buildJsonObject {
            put("entries", entries); put("meta", meta); put("pilotId", pilotId); put("owners", owners.toJson()); put("flying", flying)
        }) as JsonArray

    /** How many changes wait to go out, over every pilot connected here. */
    suspend fun pending(entries: JsonArray, meta: JsonObject, pilotIds: List<Long>, owners: Map<String, Long>, flying: Long?): Int =
        bridge.call("journal.pending", buildJsonObject {
            put("entries", entries); put("meta", meta); put("pilotIds", buildJsonArray { pilotIds.forEach { add(JsonPrimitive(it)) } })
            put("owners", owners.toJson()); put("flying", flying)
        }).jsonPrimitive.intOrNull ?: 0

    /** The server took [applied] out of [sent] (the changes that were posted): those versions are now the agreed ones. */
    suspend fun applied(meta: JsonObject, applied: JsonArray, sent: JsonArray, pilotId: Long): JsonObject =
        bridge.call("journal.applied", buildJsonObject { put("meta", meta); put("applied", applied); put("sent", sent); put("pilotId", pilotId) }) as JsonObject

    /**
     * The server's [records] folded into [entries]. A record edited on both sides keeps the server's version under its
     * id and this phone's as a "(conflict copy)" with one of [ids], so [ids] needs one fresh id per record.
     */
    suspend fun remote(entries: JsonArray, meta: JsonObject, records: JsonArray, pilotId: Long, ids: List<String>, now: Long): Remote {
        val out = bridge.call("journal.remote", buildJsonObject {
            put("entries", entries); put("meta", meta); put("records", records); put("pilotId", pilotId)
            put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }); put("now", now)
        }) as JsonObject
        return Remote(out.getValue("entries") as JsonArray, out.getValue("meta") as JsonObject, out.getValue("copies").jsonPrimitive.intOrNull ?: 0)
    }

    /** Entries the server says belong to another pilot are left for [owner]'s session. */
    suspend fun handOver(meta: JsonObject, denied: JsonArray, owner: Long): JsonObject =
        bridge.call("journal.handOver", buildJsonObject { put("meta", meta); put("denied", denied); put("owner", owner) }) as JsonObject

    /** A backup file's entries merged in (the newer copy of each wins, nothing is deleted), or why the file was refused. */
    suspend fun merge(entries: JsonArray, incoming: JsonElement): Checked<JsonArray> {
        val out = bridge.call("journal.merge", buildJsonObject { put("entries", entries); put("incoming", incoming) })
        return error(out)?.let { Checked.Refused(it) } ?: Checked.Ok((out as JsonObject).getValue("entries") as JsonArray)
    }

    /** What [merge] would do with a backup's entries, for the import prompt. */
    suspend fun mergeSummary(entries: JsonArray, incoming: JsonElement): Checked<Summary> {
        val out = bridge.call("journal.mergeSummary", buildJsonObject { put("entries", entries); put("incoming", incoming) })
        error(out)?.let { return Checked.Refused(it) }
        val o = out as JsonObject
        fun n(k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: 0
        return Checked.Ok(Summary(n("added"), n("newer"), n("kept")))
    }

    private fun Map<String, Long>.toJson() = buildJsonObject { forEach { (name, id) -> put(name, id) } }
}
